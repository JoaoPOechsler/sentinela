package dev.sentinela.central;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.sentinela.central.outbox.EventoPendente;
import dev.sentinela.central.outbox.Outbox;
import dev.sentinela.contratos.AlvoEvento;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class RetomadaOutboxTest {

    @Inject
    Outbox outbox;

    /** Executa o docker sobre o contêiner Kafka do Dev Services (imagem fixada e rótulo do Testcontainers; o Kafka do Compose não é tocado). */
    private static void docker(String acao, List<String> ids) throws IOException, InterruptedException {
        var comando = new java.util.ArrayList<String>(List.of("docker", acao));
        comando.addAll(ids);
        var processo = new ProcessBuilder(comando).redirectErrorStream(true).start();
        String saida = new String(processo.getInputStream().readAllBytes());
        assertEquals(0, processo.waitFor(), "docker " + acao + ": " + saida);
    }

    /** A mesma imagem que o Dev Services usa (fixada em application.properties). */
    private static String imagemKafka() {
        return org.eclipse.microprofile.config.ConfigProvider.getConfig()
                .getValue("quarkus.kafka.devservices.image-name", String.class);
    }

    private static List<String> contentoresKafka() throws IOException, InterruptedException {
        var processo = new ProcessBuilder("docker", "ps", "-q", "--filter", "ancestor=" + imagemKafka(),
                "--filter", "label=org.testcontainers=true")
                .redirectErrorStream(true).start();
        String saida = new String(processo.getInputStream().readAllBytes()).strip();
        processo.waitFor();
        return saida.isEmpty() ? List.of() : List.of(saida.split("\\s+"));
    }

    private long pendentes(String chave) {
        return QuarkusTransaction.requiringNew()
                .call(() -> EventoPendente.count("chave = ?1 and publicadoEm is null", chave));
    }

    @Test
    void publicaNaOrdemQuandoOKafkaVolta() throws Exception {
        List<String> kafka = contentoresKafka();
        assertFalse(kafka.isEmpty(), "contêiner do Kafka do Dev Services não encontrado");
        String chave = "retomada-" + UUID.randomUUID();

        // pausa o broker: conexões ficam sem resposta, como numa indisponibilidade
        docker("pause", kafka);
        try {
            for (int i = 1; i <= 3; i++) {
                var alvo = new AlvoEvento(chave, "n" + i, "http://x/" + i);
                QuarkusTransaction.requiringNew().run(() -> outbox.registrar("alvos", chave, alvo));
            }
            // espera mais de um ciclo de falha do publicador: nada pode ser marcado como publicado
            Thread.sleep(12_000);
            assertEquals(3, pendentes(chave));
        } finally {
            docker("unpause", kafka);
        }

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertEquals(0, pendentes(chave)));
        // entrega "pelo menos uma vez": um envio dado como falho pode ter chegado ao broker, então
        // uma repetição é aceita, mas nunca perda nem inversão
        var lidos = KafkaTeste.ler("alvos", chave, Integer.MAX_VALUE, Duration.ofSeconds(5));
        var nomes = lidos.stream().map(r -> r.value().replaceAll(".*\"nome\":\"(n\\d)\".*", "$1")).toList();
        assertEquals(List.of("n1", "n2", "n3"), nomes.stream().distinct().toList(), nomes.toString());
        for (int i = 1; i < nomes.size(); i++) {
            assertTrue(nomes.get(i).compareTo(nomes.get(i - 1)) >= 0, "fora de ordem: " + nomes);
        }
    }
}
