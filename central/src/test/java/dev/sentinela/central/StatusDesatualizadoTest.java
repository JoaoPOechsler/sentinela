package dev.sentinela.central;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.sentinela.central.sistema.Sistema;
import dev.sentinela.central.status.CalculoPainel;
import dev.sentinela.central.status.Estado;
import dev.sentinela.central.status.Painel;
import dev.sentinela.central.status.StatusService;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.junit.jupiter.api.Test;

@QuarkusTest
class StatusDesatualizadoTest {

    @Inject
    StatusService servico;

    /** Cálculo que falha (como o banco fora do ar) enquanto {@code falha} for verdadeiro. */
    static class CalculoQueFalha extends CalculoPainel {
        final AtomicBoolean falha = new AtomicBoolean(true);

        @Override
        public Calculo calcular() {
            if (falha.get()) {
                throw new IllegalStateException("banco fora do ar (simulado)");
            }
            return new Calculo(new Painel(List.of(), List.of(), Instant.now(), false), 0);
        }
    }

    private static String criaSistemaNoAr() {
        String nome = "Estavel " + UUID.randomUUID();
        QuarkusTransaction.requiringNew().run(() -> {
            var s = new Sistema();
            s.id = UUID.randomUUID().toString();
            s.nome = nome;
            s.url = "http://exemplo.local";
            s.ultimoResultadoEm = Instant.now();
            s.ultimoSucesso = true;
            s.ultimoTempoMs = 40L;
            s.persist();
        });
        return nome;
    }

    @Test
    void falhaDoCalculoMarcaDesatualizadoENuncaMostraNoAr() {
        String nome = criaSistemaNoAr();
        servico.tentarAtualizar();
        Painel antes = servico.painel();
        assertFalse(antes.desatualizado());
        assertEquals(Estado.NO_AR, antes.sistemas().stream().filter(s -> s.nome().equals(nome)).findFirst()
                .orElseThrow().estado());

        QuarkusMock.installMockForType(new CalculoQueFalha(), CalculoPainel.class);
        servico.tentarAtualizar();

        Painel depois = servico.painel();
        assertTrue(depois.desatualizado());
        assertTrue(depois.sistemas().stream().noneMatch(s -> s.estado() == Estado.NO_AR));
        assertTrue(depois.sistemas().stream().anyMatch(s -> s.nome().equals(nome)), "a lista continua visível");
        String json = given().get("/api/status").then().statusCode(200).extract().asString();
        assertTrue(json.contains("\"desatualizado\":true"), json);
        assertFalse(json.contains("\"NO_AR\""), json);
        String html = given().get("/").then().statusCode(200).extract().asString();
        assertTrue(html.contains("Dados desatualizados"));
        assertFalse(html.contains("id=\"aviso-dados\" role=\"status\" hidden"), "o aviso deve estar visível");
        assertFalse(html.contains("estado-NO_AR"), "nenhuma linha pode constar como no ar");
    }

    @Test
    void quedaEVoltaSaoRegistradasUmaVezCadaSemRepetirOErro() {
        servico.tentarAtualizar();
        var calculo = new CalculoQueFalha();
        QuarkusMock.installMockForType(calculo, CalculoPainel.class);
        List<LogRecord> registros = new CopyOnWriteArrayList<>();
        var handler = new Handler() {
            @Override
            public void publish(LogRecord r) {
                registros.add(r);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        var logger = java.util.logging.Logger.getLogger(StatusService.class.getName());
        logger.addHandler(handler);
        try {
            for (int i = 0; i < 4; i++) {
                servico.tentarAtualizar();
            }
            assertEquals(1, registros.stream().filter(r -> r.getLevel().intValue() >= Level.SEVERE.intValue()).count(),
                    "a queda deve ser registrada uma só vez, com o erro");
            assertTrue(registros.stream().filter(r -> r.getLevel().intValue() >= Level.SEVERE.intValue())
                    .allMatch(r -> r.getThrown() != null));

            calculo.falha.set(false);
            for (int i = 0; i < 3; i++) {
                servico.tentarAtualizar();
            }
            assertEquals(1, registros.stream().filter(r -> r.getLevel().intValue() == Level.INFO.intValue()
                    && r.getMessage().contains("voltou")).count(), "a volta deve ser registrada uma só vez");
            assertFalse(servico.painel().desatualizado());
        } finally {
            logger.removeHandler(handler);
        }
    }

    @Test
    void painelVelhoSemNovoCalculoFicaDesatualizado() {
        QuarkusMock.installMockForType(new CalculoPainel() {
            @Override
            public Calculo calcular() {
                return new Calculo(new Painel(List.of(), List.of(), Instant.now().minusSeconds(30), false), 0);
            }
        }, CalculoPainel.class);
        servico.tentarAtualizar();

        assertTrue(servico.painel().desatualizado());
        await().atMost(Duration.ofSeconds(1)).untilAsserted(() -> assertTrue(servico.painel().desatualizado()));
    }
}
