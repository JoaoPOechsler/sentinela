package dev.sentinela.central;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sentinela.central.incidente.Incidente;
import dev.sentinela.central.sistema.Sistema;
import dev.sentinela.central.sistema.SistemaService;
import dev.sentinela.contratos.ResultadoEvento;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ConsumidorResultadosTest {

    @Inject
    SistemaService servico;

    @Inject
    ObjectMapper mapper;

    @Test
    void mensagemInvalidaNaoParaConsumo() throws Exception {
        String id = QuarkusTransaction.requiringNew()
                .call(() -> servico.criar("Consumidor " + UUID.randomUUID(), "http://exemplo.local").id);
        Instant base = Instant.parse("2026-12-01T12:00:00Z");

        try (var produtor = new KafkaProducer<String, String>(Map.<String, Object>of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                ConfigProvider.getConfig().getValue("kafka.bootstrap.servers", String.class),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            produtor.send(new ProducerRecord<>("resultados", id, "isto não é json")).get();
            produtor.send(new ProducerRecord<>("resultados", id, "{\"eventoId\":\"nao-e-uuid\"}")).get();
            produtor.send(new ProducerRecord<>("resultados", id, "{}")).get();
            produtor.send(new ProducerRecord<>("resultados", id, null)).get();
            var repetido = new ResultadoEvento(UUID.randomUUID(), id, base, false, 500, 10, null);
            produtor.send(new ProducerRecord<>("resultados", id, mapper.writeValueAsString(repetido))).get();
            produtor.send(new ProducerRecord<>("resultados", id, mapper.writeValueAsString(repetido))).get();
            for (int i = 1; i <= 2; i++) {
                var falha = new ResultadoEvento(UUID.randomUUID(), id, base.plusSeconds(i), false, 500, 10, null);
                produtor.send(new ProducerRecord<>("resultados", id, mapper.writeValueAsString(falha))).get();
            }
        }

        // depois das mensagens inválidas, as três falhas distintas (a repetida conta uma vez) abrem o incidente
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertEquals(1, QuarkusTransaction.requiringNew().call(() -> Incidente.count("sistemaId", id)));
            assertEquals(3, QuarkusTransaction.requiringNew().call(() -> Sistema.<Sistema>findById(id)).falhasSeguidas);
        });
    }
}
