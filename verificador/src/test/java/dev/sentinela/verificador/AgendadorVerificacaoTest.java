package dev.sentinela.verificador;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.sentinela.contratos.AlvoEvento;
import dev.sentinela.contratos.ResultadoEvento;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Comportamento com o Kafka indisponível: memória limitada e retomada após falha. */
class AgendadorVerificacaoTest {

    /** Emissor que guarda as mensagens sem confirmá-las, como um Kafka fora do ar. */
    static class EmissorParado implements Emitter<ResultadoEvento> {
        final List<Message<? extends ResultadoEvento>> pendentes = new CopyOnWriteArrayList<>();
        boolean falharAoEnviar;

        @Override
        public CompletionStage<Void> send(ResultadoEvento payload) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <M extends Message<? extends ResultadoEvento>> void send(M msg) {
            if (falharAoEnviar) {
                throw new IllegalStateException("buffer cheio");
            }
            pendentes.add(msg);
        }

        @Override
        public void complete() {
        }

        @Override
        public void error(Exception e) {
        }

        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public boolean hasRequests() {
            return true;
        }
    }

    private final EmissorParado emissor = new EmissorParado();
    private final AtomicInteger verificacoes = new AtomicInteger();
    private final AgendadorVerificacao agendador = new AgendadorVerificacao();

    @BeforeEach
    void prepara() {
        agendador.registro = new RegistroAlvos();
        agendador.registro.aplicar("a", new AlvoEvento("a", "A", "http://a"));
        agendador.registro.aplicar("b", new AlvoEvento("b", "B", "http://b"));
        agendador.emissor = emissor;
        agendador.cliente = new ClienteVerificacao() {
            @Override
            public ResultadoEvento verificar(AlvoEvento alvo) {
                verificacoes.incrementAndGet();
                return new ResultadoEvento(UUID.randomUUID(), alvo.id(), Instant.now(), true, 200, 1, null);
            }
        };
    }

    private void esperarPendentes(int n) {
        await().atMost(Duration.ofSeconds(5)).until(() -> emissor.pendentes.size() == n);
    }

    @Test
    void semConfirmacaoNaoAcumulaMaisQueUmPorSistema() throws InterruptedException {
        for (int ciclo = 0; ciclo < 5; ciclo++) {
            agendador.verificarTodos();
        }
        esperarPendentes(2);
        Thread.sleep(200);
        assertEquals(2, emissor.pendentes.size());
        assertEquals(2, verificacoes.get());
    }

    @Test
    void confirmacaoLiberaOSistemaParaOProximoCiclo() {
        agendador.verificarTodos();
        esperarPendentes(2);
        emissor.pendentes.forEach(m -> m.ack());
        emissor.pendentes.clear();

        agendador.verificarTodos();
        esperarPendentes(2);
    }

    @Test
    void rejeicaoLiberaOSistemaParaOProximoCiclo() {
        agendador.verificarTodos();
        esperarPendentes(2);
        emissor.pendentes.forEach(m -> m.nack(new RuntimeException("Kafka fora do ar")));
        emissor.pendentes.clear();

        agendador.verificarTodos();
        esperarPendentes(2);
    }

    @Test
    void excecaoNoEnvioLiberaOSistema() {
        emissor.falharAoEnviar = true;
        agendador.verificarTodos();
        await().atMost(Duration.ofSeconds(5)).until(() -> verificacoes.get() == 2);

        emissor.falharAoEnviar = false;
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            agendador.verificarTodos();
            assertEquals(2, emissor.pendentes.size());
        });
    }
}
