package dev.sentinela.central.outbox;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.common.annotation.Identifier;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.jboss.logging.Logger;

/**
 * Publica no Kafka os eventos pendentes, em ordem de id. Usa um produtor próprio, e não um
 * canal, para que uma falha de envio nunca encerre o canal: o lote para na primeira falha e
 * a próxima execução tenta de novo, sozinha, quando o Kafka voltar.
 * A entrega é "pelo menos uma vez": uma queda entre o envio e a marcação repete mensagens.
 */
@ApplicationScoped
public class PublicadorOutbox {

    private static final Logger LOG = Logger.getLogger(PublicadorOutbox.class);
    private static final int TAMANHO_LOTE = 100;
    private static final Duration ESPERA_POR_REGISTRO = Duration.ofSeconds(10);
    private static final Duration RETENCAO = Duration.ofDays(7);

    @Inject
    @Identifier("default-kafka-broker")
    Map<String, Object> configuracaoKafka;

    private KafkaProducer<String, String> produtor;

    @Scheduled(every = "1s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP, identity = "publicador-outbox")
    void publicarPendentes() {
        // lê numa transação curta; o envio acontece sem transação aberta
        List<EventoPendente> lote = QuarkusTransaction.requiringNew().call(() ->
                EventoPendente.<EventoPendente>find("publicadoEm is null order by id")
                        .page(0, TAMANHO_LOTE).list());
        if (lote.isEmpty()) {
            return;
        }

        List<Long> enviados = new ArrayList<>();
        try {
            KafkaProducer<String, String> kafka = produtor();
            for (EventoPendente evento : lote) {
                kafka.send(new ProducerRecord<>(evento.topico, evento.chave, evento.conteudo))
                        .get(ESPERA_POR_REGISTRO.toMillis(), TimeUnit.MILLISECONDS);
                enviados.add(evento.id);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOG.warnf("Kafka indisponível ou recusou o evento; novo envio na próxima execução: %s", e.toString());
        } finally {
            marcarPublicados(enviados);
        }
    }

    private void marcarPublicados(List<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        Instant agora = Instant.now();
        QuarkusTransaction.requiringNew().run(() ->
                EventoPendente.update("publicadoEm = ?1 where id in ?2", agora, ids));
    }

    @Scheduled(every = "1h", concurrentExecution = Scheduled.ConcurrentExecution.SKIP, identity = "limpeza-outbox")
    void apagarAntigos() {
        Instant limite = Instant.now().minus(RETENCAO);
        long apagados = QuarkusTransaction.requiringNew().call(() ->
                EventoPendente.delete("publicadoEm < ?1", limite));
        if (apagados > 0) {
            LOG.infof("Eventos publicados há mais de 7 dias apagados: %d", apagados);
        }
    }

    /** Criado sob demanda: sem o Kafka no ar a criação pode falhar, e a próxima execução repete. */
    private KafkaProducer<String, String> produtor() {
        if (produtor == null) {
            Map<String, Object> config = new HashMap<>(configuracaoKafka);
            config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
            config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
            config.put(ProducerConfig.ACKS_CONFIG, "all");
            // um envio por vez, então a ordem se mantém; os prazos mantêm cada espera limitada
            config.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 1);
            config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 3000);
            config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 3000);
            config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 6000);
            produtor = new KafkaProducer<>(config);
        }
        return produtor;
    }

    @PreDestroy
    void fechar() {
        if (produtor != null) {
            produtor.close(Duration.ofSeconds(2));
        }
    }
}
