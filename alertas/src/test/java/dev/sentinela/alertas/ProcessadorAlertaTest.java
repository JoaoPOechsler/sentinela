package dev.sentinela.alertas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.sentinela.contratos.IncidenteEvento;
import dev.sentinela.contratos.IncidenteEvento.Tipo;
import io.quarkus.arc.ClientProxy;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ProcessadorAlertaTest {

    private static final Instant ABERTURA = Instant.parse("2026-12-17T17:32:00Z"); // 14:32 em São Paulo

    @Inject
    ProcessadorAlerta processador;

    private ProcessadorAlerta real;
    private java.util.function.LongConsumer esperaOriginal;
    private java.util.function.Predicate<String> existenciaOriginal;
    private final List<Long> esperas = new ArrayList<>();

    @BeforeEach
    void preparar() {
        real = ClientProxy.unwrap(processador);
        esperaOriginal = real.esperar;
        real.esperar = esperas::add;
        existenciaOriginal = real.existencia;
    }

    @AfterEach
    void limpar() {
        real.esperar = esperaOriginal;
        real.existencia = existenciaOriginal;
        CanalDeTeste.FALHAS.clear();
        CanalDeTeste.aoEnviar = m -> { };
    }

    private static IncidenteEvento abertura(String nome, String motivo) {
        return new IncidenteEvento(UUID.randomUUID(), UUID.randomUUID(), "s-" + nome, nome, Tipo.ABERTO,
                ABERTURA, null, motivo);
    }

    private static IncidenteEvento encerramento(String nome, long segundos, String motivo) {
        return new IncidenteEvento(UUID.randomUUID(), UUID.randomUUID(), "s-" + nome, nome, Tipo.ENCERRADO,
                ABERTURA, ABERTURA.plusSeconds(segundos), motivo);
    }

    private static long registros(IncidenteEvento e) {
        return QuarkusTransaction.requiringNew()
                .call(() -> AlertaEnviado.count("eventoId", e.eventoId().toString()));
    }

    @Test
    void mensagemDeAbertura() {
        var e = abertura("Pagamentos", "HTTP 503");
        processador.processar(e);
        assertTrue(CanalDeTeste.ENVIADAS.contains("🔴 Pagamentos está fora do ar desde 14:32. Motivo: HTTP 503"));
        assertEquals(1, registros(e));
    }

    @Test
    void mensagemDeEncerramento() {
        processador.processar(encerramento("Pagamentos", 4 * 60 + 10, "HTTP 503"));
        assertTrue(CanalDeTeste.ENVIADAS.contains("🟢 Pagamentos voltou após 4 min"));
    }

    @Test
    void sistemaRemovidoNaoVoltou() {
        processador.processar(encerramento("Removido", 3600, "Sistema removido"));
        assertTrue(CanalDeTeste.ENVIADAS.contains("⚪ Removido foi removido do monitoramento"));
    }

    @Test
    void duracoes() {
        assertEquals("menos de 1 min", Mensagens.duracao(java.time.Duration.ofSeconds(59)));
        assertEquals("1 min", Mensagens.duracao(java.time.Duration.ofSeconds(60)));
        assertEquals("59 min", Mensagens.duracao(java.time.Duration.ofSeconds(3599)));
        assertEquals("1 h", Mensagens.duracao(java.time.Duration.ofSeconds(3600)));
        assertEquals("2 h 5 min", Mensagens.duracao(java.time.Duration.ofMinutes(125)));
    }

    @Test
    void eventoRepetidoEnviaUmaVez() {
        var e = abertura("Repetido", "HTTP 500");
        processador.processar(e);
        processador.processar(e);
        assertEquals(1, CanalDeTeste.contar("Repetido"));
        assertEquals(1, registros(e));
    }

    @Test
    void falhaTentaDeNovo() {
        var e = abertura("Instavel", "HTTP 500");
        CanalDeTeste.FALHAS.put("Instavel", 2);
        processador.processar(e);
        assertEquals(1, CanalDeTeste.contar("Instavel"));
        assertEquals(1, registros(e));
        assertEquals(List.of(1_000L, 2_000L), esperas);
    }

    @Test
    void esperaCrescenteTemTeto() {
        var e = abertura("Teimoso", "HTTP 500");
        CanalDeTeste.FALHAS.put("Teimoso", 9);
        processador.processar(e);
        assertEquals(List.of(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L, 60_000L), esperas);
    }

    @Test
    void esperaPedidaPeloCanalSubstituiAEsperaCrescente() {
        var e = abertura("Limitado", "HTTP 500");
        CanalDeTeste.SEGURAS.put("Limitado", true);
        real.esperar = ms -> {
            esperas.add(ms);
            CanalDeTeste.SEGURAS.remove("Limitado");
        };
        processador.processar(e);
        assertEquals(List.of(1_000L), esperas);
        assertEquals(1, CanalDeTeste.contar("Limitado"));
    }

    @Test
    void esperaPedidaZeroNaoViraLacoSemPausa() {
        var e = abertura("Zerado", "HTTP 500");
        int[] falhas = {2};
        // o Discord pode responder 429 com retry_after 0
        CanalDeTeste.aoEnviar = m -> {
            if (falhas[0]-- > 0) {
                throw new FalhaDeEnvioException("limitado (teste)", 0);
            }
        };
        processador.processar(e);
        assertEquals(List.of(1_000L, 2_000L), esperas);
        assertEquals(1, CanalDeTeste.contar("Zerado"));
    }

    @Test
    void erroDeDadoNaConsultaNaoDerrubaOConsumidor() {
        var e = abertura("DadoRuim", "HTTP 500");
        real.existencia = id -> {
            throw new RuntimeException(new java.sql.SQLException("Data too long", "22001", 1406));
        };
        processador.processar(e);
        assertEquals(1, CanalDeTeste.contar("DadoRuim"));
        assertEquals(1, registros(e));
        assertTrue(esperas.isEmpty(), "erro definitivo não deve gerar nova tentativa");
    }

    @Test
    void registroDuplicadoPorOutraInstanciaContaComoSucesso() {
        var e = abertura("Concorrente", "HTTP 500");
        // outra instância envia e registra o mesmo evento enquanto esta ainda está enviando
        CanalDeTeste.aoEnviar = m -> QuarkusTransaction.requiringNew()
                .run(() -> new AlertaEnviado(e.eventoId().toString(), Instant.now()).persist());
        processador.processar(e);
        assertEquals(1, registros(e));
        assertEquals(1, CanalDeTeste.contar("Concorrente"));
        assertTrue(esperas.isEmpty(), "duplicidade não deve gerar nova tentativa");
    }

    @Test
    void classificaErrosDeBanco() {
        var duplicado = new java.sql.SQLIntegrityConstraintViolationException(
                "Duplicate entry 'x' for key 'alerta_enviado.PRIMARY'", "23000", 1062);
        assertEquals(ProcessadorAlerta.Tratamento.DUPLICADO,
                ProcessadorAlerta.classificar(new RuntimeException(duplicado)));
        assertEquals(ProcessadorAlerta.Tratamento.DEFINITIVO,
                ProcessadorAlerta.classificar(new RuntimeException(
                        new java.sql.SQLIntegrityConstraintViolationException("outra", "23000", 1048))));
        assertEquals(ProcessadorAlerta.Tratamento.REPETIR,
                ProcessadorAlerta.classificar(new RuntimeException(new java.sql.SQLException("sem conexão", "08S01"))));
        assertEquals(ProcessadorAlerta.Tratamento.REPETIR, ProcessadorAlerta.classificar(new RuntimeException("?")));
    }
}
