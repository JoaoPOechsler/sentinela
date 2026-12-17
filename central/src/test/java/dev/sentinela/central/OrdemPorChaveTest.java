package dev.sentinela.central;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.sentinela.central.outbox.EventoPendente;
import dev.sentinela.central.sistema.Sistema;
import dev.sentinela.central.sistema.SistemaNaoEncontradoException;
import dev.sentinela.central.sistema.SistemaService;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;

@QuarkusTest
class OrdemPorChaveTest {

    @Inject
    SistemaService servico;

    /**
     * A remoção registra o evento e segura a transação aberta; uma atualização concorrente do
     * mesmo sistema começa nesse intervalo. Com o bloqueio da linha, a atualização espera a
     * remoção e falha por sistema inexistente; sem ele, ela registraria um evento de atualização
     * depois do evento nulo e o Kafka terminaria com o sistema vivo, enquanto o banco o removeu.
     */
    @Test
    void atualizacaoConcorrenteNaoRessuscitaSistemaRemovido() throws Exception {
        String id = QuarkusTransaction.requiringNew()
                .call(() -> servico.criar("Ordem " + java.util.UUID.randomUUID(), "http://exemplo.local").id);

        var removeuSemCommitar = new CountDownLatch(1);
        var podeCommitar = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var remocao = pool.submit(() -> QuarkusTransaction.requiringNew().run(() -> {
                servico.remover(id);
                removeuSemCommitar.countDown();
                try {
                    podeCommitar.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertTrue(removeuSemCommitar.await(30, TimeUnit.SECONDS));

            var atualizacao = pool.submit(() -> QuarkusTransaction.requiringNew()
                    .run(() -> servico.atualizar(id, "Outro nome", "http://outro.local")));
            // dá tempo para a atualização correr até onde o bloqueio permitir
            Thread.sleep(1500);
            podeCommitar.countDown();

            remocao.get(30, TimeUnit.SECONDS);
            var erro = org.junit.jupiter.api.Assertions.assertThrows(ExecutionException.class,
                    () -> atualizacao.get(30, TimeUnit.SECONDS));
            assertTrue(erro.getCause() instanceof SistemaNaoEncontradoException, String.valueOf(erro.getCause()));
        } finally {
            podeCommitar.countDown();
            pool.shutdownNow();
        }

        assertEquals(0, QuarkusTransaction.requiringNew().call(() -> Sistema.count("id", id)));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertEquals(0,
                QuarkusTransaction.requiringNew().call(
                        () -> EventoPendente.count("chave = ?1 and publicadoEm is null", id))));
        var lidos = KafkaTeste.ler("alvos", id, Integer.MAX_VALUE, Duration.ofSeconds(3));
        assertNull(lidos.get(lidos.size() - 1).value(), "o último valor no Kafka deve ser a remoção");
        assertEquals(2, lidos.size());
    }
}
