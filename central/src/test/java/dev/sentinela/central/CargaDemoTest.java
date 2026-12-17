package dev.sentinela.central;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.sentinela.central.sistema.Sistema;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(CargaDemoTest.ComDemo.class)
class CargaDemoTest {

    /** Limpa o banco na partida para que a tabela de sistemas esteja vazia quando a carga rodar. */
    public static class ComDemo implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "sentinela.demo", "true",
                    "sentinela.demo.url", "http://demo.local:8080/",
                    "quarkus.flyway.clean-at-start", "true",
                    "quarkus.flyway.clean-disabled", "false");
        }
    }

    @Test
    void cadastraOsTresSistemasDeDemonstracao() {
        List<Sistema> sistemas = QuarkusTransaction.requiringNew().call(() -> Sistema.list("order by nome"));

        assertEquals(List.of("Estoque", "Loja", "Pagamentos"), sistemas.stream().map(s -> s.nome).toList());
        assertEquals("http://demo.local:8080/sistemas/loja",
                sistemas.stream().filter(s -> s.nome.equals("Loja")).findFirst().orElseThrow().url);
    }
}
