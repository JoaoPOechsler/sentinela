package dev.sentinela.verificador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.junit.QuarkusTest;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

@QuarkusTest
class FluxoVerificadorTest {

    private static HttpServer servidor;

    @BeforeAll
    static void iniciaServidor() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/ok", t -> {
            t.sendResponseHeaders(200, -1);
            t.close();
        });
        servidor.createContext("/lento", t -> {
            try {
                Thread.sleep(7000);
                t.sendResponseHeaders(200, -1);
            } catch (InterruptedException | IOException e) {
                // o verificador desistiu
            }
            t.close();
        });
        servidor.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        servidor.start();
    }

    @AfterAll
    static void paraServidor() {
        servidor.stop(0);
    }

    private static String alvoJson(String id, String caminho) {
        return "{\"id\":\"" + id + "\",\"nome\":\"" + id + "\",\"url\":\"http://127.0.0.1:"
                + servidor.getAddress().getPort() + caminho + "\"}";
    }

    private static String servidoresKafka() {
        return ConfigProvider.getConfig().getValue("kafka.bootstrap.servers", String.class);
    }

    private static void publicar(String chave, String valor) {
        try (var produtor = new KafkaProducer<String, String>(Map.<String, Object>of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, servidoresKafka(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            produtor.send(new ProducerRecord<>("alvos", chave, valor));
            produtor.flush();
        }
    }

    private static KafkaConsumer<String, String> novoConsumidor() {
        var consumidor = new KafkaConsumer<String, String>(Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, servidoresKafka(),
                ConsumerConfig.GROUP_ID_CONFIG, "teste-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
        consumidor.subscribe(List.of("resultados"));
        return consumidor;
    }

    /** Lê o tópico desde o início durante o prazo e devolve as mensagens com a chave dada. */
    private static List<ConsumerRecord<String, String>> lerResultados(String chave, Duration prazo, int minimo) {
        var achados = new java.util.ArrayList<ConsumerRecord<String, String>>();
        try (var consumidor = novoConsumidor()) {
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

    private static ConsumerRecord<String, String> esperarResultado(String chave) {
        var achados = lerResultados(chave, Duration.ofSeconds(15), 1);
        assertTrue(!achados.isEmpty(), "sem resultado para " + chave);
        return achados.get(0);
    }

    @Test
    void publicaResultadoDoAlvo() {
        publicar("fluxo-ok", alvoJson("fluxo-ok", "/ok"));

        var r = esperarResultado("fluxo-ok");
        assertEquals("fluxo-ok", r.key());
        assertTrue(r.value().contains("\"sucesso\":true"), r.value());
        assertTrue(r.value().contains("\"sistemaId\":\"fluxo-ok\""), r.value());
        assertTrue(r.value().matches(".*\"verificadoEm\":\"\\d{4}-\\d{2}-\\d{2}T[^\"]*Z\".*"), r.value());
    }

    @Test
    void alvoLentoNaoAtrasaOutro() {
        publicar("fluxo-lento", alvoJson("fluxo-lento", "/lento"));
        publicar("fluxo-rapido", alvoJson("fluxo-rapido", "/ok"));

        long inicio = System.nanoTime();
        esperarResultado("fluxo-rapido");
        long ms = (System.nanoTime() - inicio) / 1_000_000;
        assertTrue(ms < 3000, "demorou " + ms + " ms");
    }

    @Test
    void mensagemInvalidaNaoParaConsumo() {
        publicar("fluxo-quebrado", "{json quebrado");
        publicar("fluxo-depois", alvoJson("fluxo-depois", "/ok"));

        esperarResultado("fluxo-depois");
    }

    @Test
    void valorNuloRemoveAlvo() throws InterruptedException {
        publicar("fluxo-removido", alvoJson("fluxo-removido", "/ok"));
        // há resultados contínuos antes da remoção (o intervalo de teste é 1 s)
        assertTrue(lerResultados("fluxo-removido", Duration.ofSeconds(15), 3).size() >= 3);

        publicar("fluxo-removido", null);
        Thread.sleep(3000); // deixa terminar qualquer verificação em andamento
        int antes = lerResultados("fluxo-removido", Duration.ofSeconds(3), Integer.MAX_VALUE).size();
        assertTrue(antes >= 3);
        Thread.sleep(3000);
        int depois = lerResultados("fluxo-removido", Duration.ofSeconds(3), Integer.MAX_VALUE).size();
        assertEquals(antes, depois, "ainda chegam resultados após a remoção");
    }
}
