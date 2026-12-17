package dev.sentinela.central;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.sentinela.central.outbox.EventoPendente;
import dev.sentinela.central.outbox.Outbox;
import dev.sentinela.contratos.AlvoEvento;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.TransactionalException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class OutboxTest {

    @Inject
    Outbox outbox;

    private long pendentesDaChave(String chave) {
        return QuarkusTransaction.requiringNew().call(() -> EventoPendente.count("chave", chave));
    }

    @Test
    void rollbackNaoPublica() {
        String chave = "rollback-" + UUID.randomUUID();

        assertThrows(IllegalStateException.class, () -> QuarkusTransaction.requiringNew().run(() -> {
            outbox.registrar("alvos", chave, new AlvoEvento(chave, "x", "http://x"));
            throw new IllegalStateException("desfaz");
        }));

        assertEquals(0, pendentesDaChave(chave));
        assertTrue(KafkaTeste.ler("alvos", chave, 1, Duration.ofSeconds(3)).isEmpty());
    }

    @Test
    void exigeTransacaoAtiva() {
        assertThrows(TransactionalException.class, () -> outbox.registrar("alvos", "sem-tx", null));
    }

    @Test
    void publicaNaOrdem() {
        String chave = "ordem-" + UUID.randomUUID();
        for (int i = 1; i <= 3; i++) {
            var alvo = new AlvoEvento(chave, "nome-" + i, "http://x/" + i);
            QuarkusTransaction.requiringNew().run(() -> outbox.registrar("alvos", chave, alvo));
        }

        var lidos = KafkaTeste.ler("alvos", chave, 3, Duration.ofSeconds(20));

        assertEquals(3, lidos.size());
        for (int i = 0; i < 3; i++) {
            assertTrue(lidos.get(i).value().startsWith("{\"id\""), lidos.get(i).value());
            assertTrue(lidos.get(i).value().contains("\"nome\":\"nome-" + (i + 1) + "\""), lidos.get(i).value());
        }
    }

    @Test
    void valorNuloViraMensagemNula() {
        String chave = "nulo-" + UUID.randomUUID();
        QuarkusTransaction.requiringNew().run(() -> outbox.registrar("alvos", chave, null));

        List<org.apache.kafka.clients.consumer.ConsumerRecord<String, String>> lidos =
                KafkaTeste.ler("alvos", chave, 1, Duration.ofSeconds(20));

        assertEquals(1, lidos.size());
        assertNull(lidos.get(0).value());
    }
}
