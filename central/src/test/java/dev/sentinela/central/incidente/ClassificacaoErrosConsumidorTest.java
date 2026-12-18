package dev.sentinela.central.incidente;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import dev.sentinela.contratos.ResultadoEvento;
import jakarta.persistence.PersistenceException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Testa {@code consumir} com um processador falso: cada tipo de erro tem um destino. */
class ClassificacaoErrosConsumidorTest {

    /** Falha com os erros da fila e depois conta as chamadas bem-sucedidas. */
    static class ProcessadorFalso extends ProcessadorResultado {
        final List<RuntimeException> falhas = new ArrayList<>();
        int chamadas;
        int sucessos;

        @Override
        public void processar(ResultadoEvento r) {
            chamadas++;
            if (!falhas.isEmpty()) {
                throw falhas.remove(0);
            }
            sucessos++;
        }
    }

    ProcessadorFalso processador;
    ConsumidorResultados consumidor;
    List<Long> esperas;
    String mensagem;

    @BeforeEach
    void preparar() throws Exception {
        processador = new ProcessadorFalso();
        esperas = new ArrayList<>();
        consumidor = new ConsumidorResultados();
        consumidor.mapper = new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        consumidor.processador = processador;
        consumidor.esperar = esperas::add;
        mensagem = consumidor.mapper.writeValueAsString(
                new ResultadoEvento(UUID.randomUUID(), "sis-1", Instant.now(), false, 500, 1, null));
    }

    private static PersistenceException banco(SQLException causa) {
        return new PersistenceException("erro de banco", causa);
    }

    @Test
    void transitorioRepeteComEsperaCrescenteEDepoisConclui() {
        processador.falhas.add(banco(new SQLException("sem conexão", "08S01")));
        processador.falhas.add(banco(new SQLException("deadlock", "40001", 1213)));
        processador.falhas.add(banco(new SQLException("desconhecido")));

        consumidor.consumir(mensagem);

        assertEquals(4, processador.chamadas);
        assertEquals(1, processador.sucessos);
        assertEquals(List.of(500L, 1000L, 2000L), esperas);
    }

    @Test
    void esperaNaoPassaDoLimite() {
        for (int i = 0; i < 8; i++) {
            processador.falhas.add(banco(new SQLException("fora", "08001")));
        }

        consumidor.consumir(mensagem);

        assertEquals(ConsumidorResultados.ESPERA_MAXIMA_MS, esperas.get(esperas.size() - 1));
        assertTrue(esperas.stream().allMatch(e -> e <= ConsumidorResultados.ESPERA_MAXIMA_MS));
    }

    @Test
    void duplicidadeDaChaveDoResultadoContaComoSucesso() {
        processador.falhas.add(banco(new SQLIntegrityConstraintViolationException(
                "Duplicate entry 'x' for key 'resultado.PRIMARY'", "23000", 1062)));

        consumidor.consumir(mensagem);

        assertEquals(1, processador.chamadas);
        assertTrue(esperas.isEmpty());
    }

    @Test
    void outraViolacaoDeIntegridadeEhDescartada() {
        processador.falhas.add(banco(new SQLIntegrityConstraintViolationException(
                "Duplicate entry 'y' for key 'incidente.uk_incidente_um_aberto'", "23000", 1062)));

        consumidor.consumir(mensagem);

        assertEquals(1, processador.chamadas);
        assertEquals(0, processador.sucessos);
        assertTrue(esperas.isEmpty());
    }

    @Test
    void erroDeDadoEhDescartado() {
        processador.falhas.add(banco(new SQLException("Data too long", "22001", 1406)));

        consumidor.consumir(mensagem);

        assertEquals(1, processador.chamadas);
        assertTrue(esperas.isEmpty());
    }

    @Test
    void erroQueNaoEhDoBancoEhDescartado() {
        processador.falhas.add(new IllegalStateException("bug"));

        consumidor.consumir(mensagem);

        assertEquals(1, processador.chamadas);
        assertTrue(esperas.isEmpty());
    }
}
