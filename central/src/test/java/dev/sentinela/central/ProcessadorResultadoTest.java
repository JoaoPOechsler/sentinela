package dev.sentinela.central;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sentinela.central.incidente.Incidente;
import dev.sentinela.central.incidente.ProcessadorResultado;
import dev.sentinela.central.outbox.EventoPendente;
import dev.sentinela.central.resultado.LimpezaResultados;
import dev.sentinela.central.resultado.Resultado;
import dev.sentinela.central.sistema.Sistema;
import dev.sentinela.central.sistema.SistemaService;
import dev.sentinela.contratos.ResultadoEvento;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ProcessadorResultadoTest {

    /** Instantes relativos a agora: nenhum teste depende da data em que roda. */
    private static final Instant BASE = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    @Inject
    ProcessadorResultado processador;

    @Inject
    SistemaService servico;

    @Inject
    LimpezaResultados limpeza;

    @Inject
    RelogioTeste relogio;

    @Inject
    ObjectMapper mapper;

    @Inject
    io.quarkus.scheduler.Scheduler agendador;

    private String novoSistema() {
        return QuarkusTransaction.requiringNew()
                .call(() -> servico.criar("Incidente " + UUID.randomUUID(), "http://exemplo.local").id);
    }

    private static ResultadoEvento resultado(String sistemaId, int segundo, boolean sucesso) {
        return new ResultadoEvento(UUID.randomUUID(), sistemaId, BASE.plusSeconds(segundo), sucesso,
                sucesso ? 200 : 503, 42, null);
    }

    private void falhas(String id, int quantas, int primeiroSegundo) {
        for (int i = 0; i < quantas; i++) {
            processador.processar(resultado(id, primeiroSegundo + i, false));
        }
    }

    private static List<Incidente> incidentes(String id) {
        return QuarkusTransaction.requiringNew().call(() -> Incidente.list("sistemaId = ?1 order by id", id));
    }

    private static Sistema sistema(String id) {
        return QuarkusTransaction.requiringNew().call(() -> Sistema.<Sistema>findById(id));
    }

    private List<JsonNode> eventos(String id) {
        return QuarkusTransaction.requiringNew().call(() ->
                EventoPendente.<EventoPendente>list("topico = 'incidentes' and chave = ?1 order by id", id)
                        .stream().map(e -> {
                            try {
                                return mapper.readTree(e.conteudo);
                            } catch (Exception ex) {
                                throw new IllegalStateException(ex);
                            }
                        }).toList());
    }

    @Test
    void duasFalhasNaoAbrem() {
        String id = novoSistema();
        falhas(id, 2, 0);

        assertTrue(incidentes(id).isEmpty());
        assertEquals(2, sistema(id).falhasSeguidas);
        assertTrue(eventos(id).isEmpty());
    }

    @Test
    void terceiraFalhaAbre() {
        String id = novoSistema();
        falhas(id, 3, 0);

        var abertos = incidentes(id);
        assertEquals(1, abertos.size());
        assertNull(abertos.get(0).encerradoEm);
        assertEquals("HTTP 503", abertos.get(0).motivo);
        assertEquals(BASE.plusSeconds(2), abertos.get(0).abertoEm);
        var eventos = eventos(id);
        assertEquals(1, eventos.size());
        assertEquals("ABERTO", eventos.get(0).get("tipo").asText());
        assertEquals(abertos.get(0).codigo, eventos.get(0).get("incidenteId").asText());
        assertEquals(id, eventos.get(0).get("sistemaId").asText());
    }

    @Test
    void motivoUsaOErroQuandoNaoHaStatus() {
        String id = novoSistema();
        processador.processar(resultado(id, 0, false));
        processador.processar(resultado(id, 1, false));
        processador.processar(new ResultadoEvento(UUID.randomUUID(), id, BASE.plusSeconds(2), false, null, 5,
                "x".repeat(600)));

        assertEquals("x".repeat(500), incidentes(id).get(0).motivo);
    }

    @Test
    void quartaFalhaNaoAbreOutro() {
        String id = novoSistema();
        falhas(id, 4, 0);

        assertEquals(1, incidentes(id).size());
        assertEquals(1, eventos(id).size());
        assertEquals(4, sistema(id).falhasSeguidas);
    }

    @Test
    void sucessoZeraContagem() {
        String id = novoSistema();
        falhas(id, 2, 0);
        processador.processar(resultado(id, 2, true));
        falhas(id, 2, 3);

        assertTrue(incidentes(id).isEmpty());
        assertEquals(2, sistema(id).falhasSeguidas);
    }

    @Test
    void sucessoEncerra() {
        String id = novoSistema();
        falhas(id, 3, 0);
        processador.processar(resultado(id, 3, true));

        var incidente = incidentes(id).get(0);
        assertEquals(BASE.plusSeconds(3), incidente.encerradoEm);
        assertEquals("HTTP 503", incidente.motivo);
        var eventos = eventos(id);
        assertEquals(2, eventos.size());
        assertEquals("ENCERRADO", eventos.get(1).get("tipo").asText());
        assertEquals(eventos.get(0).get("incidenteId").asText(), eventos.get(1).get("incidenteId").asText());
        assertEquals("HTTP 503", eventos.get(1).get("motivo").asText());
        assertFalse(eventos.get(0).get("eventoId").asText().equals(eventos.get(1).get("eventoId").asText()));

        // nova sequência de falhas abre um incidente novo
        falhas(id, 3, 10);
        assertEquals(2, incidentes(id).size());
    }

    @Test
    void atualizaUltimoEstadoDoSistema() {
        String id = novoSistema();
        processador.processar(new ResultadoEvento(UUID.randomUUID(), id, BASE, true, 200, 77, null));

        var s = sistema(id);
        assertEquals(BASE, s.ultimoResultadoEm);
        assertEquals(Boolean.TRUE, s.ultimoSucesso);
        assertEquals(77L, s.ultimoTempoMs);
    }

    @Test
    void resultadoRepetidoNaoConta() {
        String id = novoSistema();
        var repetido = resultado(id, 0, false);
        for (int i = 0; i < 3; i++) {
            processador.processar(repetido);
        }

        assertEquals(1, sistema(id).falhasSeguidas);
        assertEquals(1, QuarkusTransaction.requiringNew().call(() -> Resultado.count("sistemaId", id)));
    }

    @Test
    void resultadoAtrasadoFicaNoHistoricoMasNaoMudaEstado() {
        String id = novoSistema();
        falhas(id, 3, 10);
        // sucesso com horário anterior às falhas: não pode encerrar o incidente
        processador.processar(resultado(id, 0, true));

        assertNull(incidentes(id).get(0).encerradoEm);
        var s = sistema(id);
        assertEquals(3, s.falhasSeguidas);
        assertEquals(BASE.plusSeconds(12), s.ultimoResultadoEm);
        assertEquals(Boolean.FALSE, s.ultimoSucesso);
        assertEquals(4, QuarkusTransaction.requiringNew().call(() -> Resultado.count("sistemaId", id)));
        assertEquals(1, eventos(id).size());
    }

    @Test
    void sistemaRemovidoEhIgnorado() {
        String id = UUID.randomUUID().toString();
        long resultadosAntes = QuarkusTransaction.requiringNew().call(() -> Resultado.count());
        long eventosAntes = QuarkusTransaction.requiringNew().call(() -> EventoPendente.count());

        processador.processar(resultado(id, 0, false));

        assertEquals(resultadosAntes, QuarkusTransaction.requiringNew().call(() -> Resultado.count()));
        assertEquals(eventosAntes, QuarkusTransaction.requiringNew().call(() -> EventoPendente.count()));
    }

    @Test
    void removerEncerraIncidente() {
        String id = novoSistema();
        falhas(id, 3, 0);
        Instant removidoEm = BASE.plus(1, ChronoUnit.DAYS);
        relogio.fixar(removidoEm);
        try {
            QuarkusTransaction.requiringNew().run(() -> servico.remover(id));
        } finally {
            relogio.liberar();
        }

        var incidente = incidentes(id).get(0);
        assertEquals("Sistema removido", incidente.motivo);
        assertEquals(removidoEm, incidente.encerradoEm);
        var eventos = eventos(id);
        assertEquals("ENCERRADO", eventos.get(eventos.size() - 1).get("tipo").asText());
        assertEquals("Sistema removido", eventos.get(eventos.size() - 1).get("motivo").asText());

        // resultado atrasado depois da remoção: ignorado, sem novo incidente
        processador.processar(resultado(id, 20, false));
        assertEquals(1, incidentes(id).size());
        assertEquals(2, eventos(id).size());
    }

    @Test
    void removerSemIncidenteNaoGeraEvento() {
        String id = novoSistema();
        QuarkusTransaction.requiringNew().run(() -> servico.remover(id));

        assertTrue(eventos(id).isEmpty());
    }

    @Test
    void limpezaAgendadaNaoRodaNosTestes() {
        assertNull(agendador.getScheduledJob("limpeza-resultados"));
    }

    @Test
    void limpezaApagaSomenteAntigos() {
        String id = novoSistema();
        Instant agora = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String antigo = UUID.randomUUID().toString();
        String recente = UUID.randomUUID().toString();
        QuarkusTransaction.requiringNew().run(() -> {
            gravar(antigo, id, agora.minus(8, ChronoUnit.DAYS));
            gravar(recente, id, agora.minus(6, ChronoUnit.DAYS));
        });
        relogio.fixar(agora);
        try {
            limpeza.apagarAntigos();
        } finally {
            relogio.liberar();
        }

        assertNull(QuarkusTransaction.requiringNew().call(() -> Resultado.findById(antigo)));
        assertNotNull(QuarkusTransaction.requiringNew().call(() -> Resultado.findById(recente)));
    }

    private static void gravar(String eventoId, String sistemaId, Instant quando) {
        var r = new Resultado();
        r.eventoId = eventoId;
        r.sistemaId = sistemaId;
        r.verificadoEm = quando;
        r.sucesso = true;
        r.tempoMs = 1;
        r.persist();
    }
}
