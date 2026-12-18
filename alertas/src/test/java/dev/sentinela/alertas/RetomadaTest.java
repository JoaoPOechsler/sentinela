package dev.sentinela.alertas;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sentinela.contratos.IncidenteEvento;
import dev.sentinela.contratos.IncidenteEvento.Tipo;
import io.smallrye.reactive.messaging.ChannelRegistry;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class RetomadaTest {

    @Inject
    ObjectMapper mapper;

    @Inject
    ChannelRegistry canais;

    @AfterEach
    void religar() {
        canais.getPausable("incidentes").resume();
        CanalDeTeste.SEGURAS.clear();
    }

    private String json(String nome, Tipo tipo) throws Exception {
        var agora = Instant.parse("2026-12-17T17:32:00Z");
        return mapper.writeValueAsString(new IncidenteEvento(UUID.randomUUID(), UUID.randomUUID(), "s", nome, tipo,
                agora, tipo == Tipo.ENCERRADO ? agora.plusSeconds(240) : null, "HTTP 503"));
    }

    @Test
    void retomaEventosPendentes() throws Exception {
        var consumo = canais.getPausable("incidentes");
        consumo.pause();
        await().atMost(Duration.ofSeconds(10)).until(consumo::isPaused);
        // dá tempo de qualquer mensagem em voo terminar antes de publicar
        Thread.sleep(2_000);

        KafkaTeste.publicar("s", json("Retomada1", Tipo.ABERTO));
        KafkaTeste.publicar("s", json("Retomada2", Tipo.ENCERRADO));
        Thread.sleep(3_000);
        assertEquals(0, CanalDeTeste.contar("Retomada"), "o consumidor parado não pode enviar");

        consumo.resume();
        await().atMost(Duration.ofSeconds(30)).until(() -> CanalDeTeste.contar("Retomada") == 2);
        var ordem = CanalDeTeste.ENVIADAS.stream().filter(m -> m.contains("Retomada")).toList();
        assertEquals("🔴 Retomada1 está fora do ar desde 14:32. Motivo: HTTP 503", ordem.get(0));
        assertEquals("🟢 Retomada2 voltou após 4 min", ordem.get(1));
    }

    @Test
    void mensagemInvalidaNaoParaConsumo() throws Exception {
        KafkaTeste.publicar("s", "isto não é json");
        KafkaTeste.publicar("s", "{\"eventoId\":null}");
        KafkaTeste.publicar("s", json("AposInvalida", Tipo.ABERTO));
        await().atMost(Duration.ofSeconds(30)).until(() -> CanalDeTeste.contar("AposInvalida") == 1);
    }

    /**
     * Uma mensagem fica sem confirmação por mais que o limite padrão do conector (60 s) enquanto o
     * canal está fora. O canal precisa sobreviver e, na volta, enviar tudo, na ordem.
     * Sem {@code throttled.unprocessed-record-max-age.ms=0}, este teste falha.
     */
    @Test
    void canalForaPorMaisDe60sNaoDerrubaOConsumo() throws Exception {
        CanalDeTeste.SEGURAS.put("Segurada", true);
        KafkaTeste.publicar("s", json("Segurada1", Tipo.ABERTO));
        KafkaTeste.publicar("s", json("Segurada2", Tipo.ENCERRADO));

        // mais que os 60 s do limite padrão, mais a verificação periódica do conector
        Thread.sleep(Duration.ofSeconds(75).toMillis());
        assertEquals(0, CanalDeTeste.contar("Segurada"));

        CanalDeTeste.SEGURAS.clear();
        // a espera nunca fica abaixo do passo crescente, que já chegou ao teto de 60 s
        await().atMost(Duration.ofSeconds(90)).until(() -> CanalDeTeste.contar("Segurada") == 2);
        var ordem = CanalDeTeste.ENVIADAS.stream().filter(m -> m.contains("Segurada")).toList();
        assertEquals("🔴 Segurada1 está fora do ar desde 14:32. Motivo: HTTP 503", ordem.get(0));
        assertEquals("🟢 Segurada2 voltou após 4 min", ordem.get(1));
    }
}
