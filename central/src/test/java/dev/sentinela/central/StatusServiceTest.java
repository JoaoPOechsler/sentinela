package dev.sentinela.central;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.sentinela.central.incidente.Incidente;
import dev.sentinela.central.resultado.Resultado;
import dev.sentinela.central.sistema.Sistema;
import dev.sentinela.central.status.CalculoPainel;
import dev.sentinela.central.status.Estado;
import dev.sentinela.central.status.Painel;
import dev.sentinela.central.status.ResumoIncidente;
import dev.sentinela.central.status.StatusSistema;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class StatusServiceTest {

    @Inject
    CalculoPainel servico;

    @Inject
    RelogioTeste relogio;

    private Instant agora;

    @BeforeEach
    void fixaRelogio() {
        agora = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        relogio.fixar(agora);
    }

    /** Os testes de listagem precisam de um banco sem incidentes de outros testes. */
    private void apagaIncidentes() {
        QuarkusTransaction.requiringNew().run(() -> Incidente.deleteAll());
    }

    @AfterEach
    void liberaRelogio() {
        relogio.liberar();
    }

    private Sistema criaSistema(Instant ultimoResultado, Boolean sucesso, Long tempoMs, int falhas) {
        return QuarkusTransaction.requiringNew().call(() -> {
            var s = new Sistema();
            s.id = UUID.randomUUID().toString();
            s.nome = "Sistema " + s.id;
            s.url = "http://exemplo.local/" + s.id;
            s.ultimoResultadoEm = ultimoResultado;
            s.ultimoSucesso = sucesso;
            s.ultimoTempoMs = tempoMs;
            s.falhasSeguidas = falhas;
            s.persist();
            return s;
        });
    }

    private void criaResultado(Sistema s, Instant quando, boolean sucesso) {
        QuarkusTransaction.requiringNew().run(() -> {
            var r = new Resultado();
            r.eventoId = UUID.randomUUID().toString();
            r.sistemaId = s.id;
            r.verificadoEm = quando;
            r.sucesso = sucesso;
            r.tempoMs = 50;
            r.persist();
        });
    }

    private Incidente abreIncidente(Sistema s, Instant abertoEm, Instant encerradoEm) {
        return QuarkusTransaction.requiringNew().call(() -> {
            var i = new Incidente();
            i.codigo = UUID.randomUUID().toString();
            i.sistemaId = s.id;
            i.sistemaNome = s.nome;
            i.abertoEm = abertoEm;
            i.encerradoEm = encerradoEm;
            i.motivo = "HTTP 503";
            i.persist();
            return i;
        });
    }

    private StatusSistema statusDe(Sistema s) {
        Painel painel = servico.calcular().painel();
        return painel.sistemas().stream().filter(x -> x.id().equals(s.id)).findFirst().orElseThrow();
    }

    @Test
    void semResultadoHa61sEhSemDados() {
        var s = criaSistema(agora.minusSeconds(61), true, 80L, 0);

        var status = statusDe(s);

        assertEquals(Estado.SEM_DADOS, status.estado());
        assertNull(status.tempoMs());
    }

    @Test
    void resultadoHaExatamente60sAindaEhNoAr() {
        var s = criaSistema(agora.minusSeconds(60), true, 80L, 0);

        var status = statusDe(s);

        assertEquals(Estado.NO_AR, status.estado());
        assertEquals(80L, status.tempoMs());
        assertNull(status.foraDesde());
    }

    @Test
    void sistemaNovoEhSemDados() {
        var s = criaSistema(null, null, null, 0);

        var status = statusDe(s);

        assertEquals(Estado.SEM_DADOS, status.estado());
        assertNull(status.disponibilidade24h());
        assertNull(status.tempoMs());
    }

    @Test
    void incidenteAbertoEhFora() {
        var s = criaSistema(agora.minusSeconds(5), false, 5000L, 3);
        var abertoEm = agora.minusSeconds(120);
        abreIncidente(s, abertoEm, null);

        var status = statusDe(s);

        assertEquals(Estado.FORA, status.estado());
        assertEquals(abertoEm, status.foraDesde());
        assertNull(status.tempoMs());
    }

    @Test
    void antesDaTerceiraFalhaContinuaNoAr() {
        var s = criaSistema(agora.minusSeconds(5), false, 5000L, 2);

        var status = statusDe(s);

        assertEquals(Estado.NO_AR, status.estado());
        assertNull(status.foraDesde());
    }

    @Test
    void semDadosTemPrioridadeSobreIncidenteAberto() {
        var s = criaSistema(agora.minusSeconds(300), false, 5000L, 3);
        abreIncidente(s, agora.minusSeconds(400), null);

        var status = statusDe(s);

        assertEquals(Estado.SEM_DADOS, status.estado());
        assertNull(status.foraDesde());
    }

    @Test
    void incidenteEncerradoNaoMarcaForaEMostraTempoSeOUltimoFoiSucesso() {
        var s = criaSistema(agora.minusSeconds(5), true, 84L, 0);
        abreIncidente(s, agora.minusSeconds(600), agora.minusSeconds(300));

        var status = statusDe(s);

        assertEquals(Estado.NO_AR, status.estado());
        assertEquals(84L, status.tempoMs());
    }

    @Test
    void calculaDisponibilidade() {
        var s = criaSistema(agora.minusSeconds(5), true, 80L, 0);
        criaResultado(s, agora.minusSeconds(10), true);
        criaResultado(s, agora.minusSeconds(20), true);
        criaResultado(s, agora.minusSeconds(30), true);
        criaResultado(s, agora.minusSeconds(40), false);
        criaResultado(s, agora.minus(Duration.ofHours(25)), false);

        var status = statusDe(s);

        assertEquals(75.0, status.disponibilidade24h());
    }

    @Test
    void comFalhasNuncaMostra100PorCento() {
        var s = criaSistema(agora.minusSeconds(5), true, 80L, 0);
        QuarkusTransaction.requiringNew().run(() -> {
            for (int i = 0; i < 1999; i++) {
                var r = new Resultado();
                r.eventoId = UUID.randomUUID().toString();
                r.sistemaId = s.id;
                r.verificadoEm = agora.minusSeconds(10 + i);
                r.sucesso = true;
                r.tempoMs = 50;
                r.persist();
            }
        });
        criaResultado(s, agora.minusSeconds(5000), false);

        assertEquals(99.9, statusDe(s).disponibilidade24h());
    }

    @Test
    void listaAte20IncidentesDosMaisRecentesParaOsMaisAntigos() {
        apagaIncidentes();
        var s = criaSistema(agora.minusSeconds(5), true, 80L, 0);
        var base = agora.minus(Duration.ofDays(1));
        for (int i = 0; i < 22; i++) {
            abreIncidente(s, base.plusSeconds(i), i == 21 ? null : base.plusSeconds(i + 1));
        }

        List<ResumoIncidente> incidentes = servico.calcular().painel().incidentes();

        assertEquals(20, incidentes.size());
        assertEquals(base.plusSeconds(21), incidentes.get(0).abertoEm());
        assertNull(incidentes.get(0).encerradoEm());
        assertEquals(base.plusSeconds(2), incidentes.get(19).abertoEm());
        assertEquals(s.nome, incidentes.get(0).sistemaNome());
        assertNotNull(incidentes.get(0).id());
    }

    @Test
    void idDoIncidenteEhOCodigoPublico() {
        apagaIncidentes();
        var s = criaSistema(agora.minusSeconds(5), false, 5L, 3);
        var incidente = abreIncidente(s, agora.minusSeconds(100), null);

        var resumo = servico.calcular().painel().incidentes().get(0);

        assertEquals(UUID.fromString(incidente.codigo), resumo.id());
        assertEquals("HTTP 503", resumo.motivo());
    }
}
