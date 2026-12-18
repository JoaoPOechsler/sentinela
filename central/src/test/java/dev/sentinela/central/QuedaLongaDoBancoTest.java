package dev.sentinela.central;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sentinela.central.incidente.ProcessadorResultado;
import dev.sentinela.central.resultado.Resultado;
import dev.sentinela.central.sistema.SistemaService;
import dev.sentinela.contratos.ResultadoEvento;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

/**
 * O banco "cai" para uma mensagem por mais tempo que o limite padrão do conector (60 s) para
 * mensagem sem confirmação. O canal precisa sobreviver e processar tudo quando o banco voltar.
 * Sem {@code throttled.unprocessed-record-max-age.ms=0}, este teste falha.
 */
@QuarkusTest
class QuedaLongaDoBancoTest {

    /** Delega ao processador real, mas falha como um banco fora do ar para o sistema marcado. */
    @Alternative
    @Priority(1)
    @ApplicationScoped
    public static class ProcessadorComQueda extends ProcessadorResultado {
        static final AtomicReference<String> SISTEMA_FORA = new AtomicReference<>();

        @Override
        @Transactional
        public void processar(ResultadoEvento r) {
            if (r.sistemaId().equals(SISTEMA_FORA.get())) {
                throw new PersistenceException("banco fora do ar", new SQLException("sem conexão", "08S01"));
            }
            super.processar(r);
        }
    }

    @Inject
    SistemaService servico;

    @Inject
    ObjectMapper mapper;

    @Test
    void bancoForaPorMaisDe60sNaoDerrubaOCanal() throws Exception {
        String id = QuarkusTransaction.requiringNew()
                .call(() -> servico.criar("Queda " + UUID.randomUUID(), "http://exemplo.local").id);
        var primeiro = new ResultadoEvento(UUID.randomUUID(), id, Instant.now(), false, 500, 1, null);
        var segundo = new ResultadoEvento(UUID.randomUUID(), id, Instant.now().plusSeconds(1), false, 500, 1, null);

        ProcessadorComQueda.SISTEMA_FORA.set(id);
        try (var produtor = new KafkaProducer<String, String>(Map.<String, Object>of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                ConfigProvider.getConfig().getValue("kafka.bootstrap.servers", String.class),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            produtor.send(new ProducerRecord<>("resultados", id, mapper.writeValueAsString(primeiro))).get();
            produtor.send(new ProducerRecord<>("resultados", id, mapper.writeValueAsString(segundo))).get();

            // mais que os 60 s do limite padrão, mais a verificação periódica do conector
            Thread.sleep(Duration.ofSeconds(75).toMillis());
            assertEquals(0, QuarkusTransaction.requiringNew().call(() -> Resultado.count("sistemaId", id)));
        } finally {
            ProcessadorComQueda.SISTEMA_FORA.set(null);
        }

        await().atMost(Duration.ofSeconds(40)).untilAsserted(() ->
                assertEquals(2, QuarkusTransaction.requiringNew().call(() -> Resultado.count("sistemaId", id))));
    }
}
