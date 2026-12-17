package dev.sentinela.central;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.eclipse.microprofile.config.ConfigProvider;

/** Leitura de tópicos nos testes, desde o início e com um grupo novo a cada chamada. */
final class KafkaTeste {

    private KafkaTeste() {
    }

    /** Lê o tópico até achar o mínimo de mensagens com a chave, ou até o prazo acabar. */
    static List<ConsumerRecord<String, String>> ler(String topico, String chave, int minimo, Duration prazo) {
        var achados = new ArrayList<ConsumerRecord<String, String>>();
        try (var consumidor = new KafkaConsumer<String, String>(Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                ConfigProvider.getConfig().getValue("kafka.bootstrap.servers", String.class),
                ConsumerConfig.GROUP_ID_CONFIG, "teste-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumidor.subscribe(List.of(topico));
            long fim = System.nanoTime() + prazo.toNanos();
            while (System.nanoTime() < fim && achados.size() < minimo) {
                for (var r : consumidor.poll(Duration.ofMillis(200))) {
                    if (chave.equals(r.key())) {
                        achados.add(r);
                    }
                }
            }
        }
        return achados;
    }
}
