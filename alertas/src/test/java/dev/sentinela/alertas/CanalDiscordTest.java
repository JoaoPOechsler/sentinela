package dev.sentinela.alertas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Sem Quarkus: o canal contra um servidor local; nenhum webhook real é usado. */
class CanalDiscordTest {

    private static final String TOKEN = "SEGREDO-do-token-123";
    private static final String CAMINHO = "/api/webhooks/42/" + TOKEN;

    private final ObjectMapper mapper = new ObjectMapper();
    private final CopyOnWriteArrayList<String> corpos = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<String> tipos = new CopyOnWriteArrayList<>();
    private final AtomicInteger status = new AtomicInteger(204);
    private volatile String respostaCorpo = "";
    private HttpServer servidor;
    private URI endereco;

    @BeforeEach
    void subir() throws Exception {
        servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        servidor.createContext("/", troca -> {
            corpos.add(new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            tipos.add(troca.getRequestHeaders().getFirst("Content-Type"));
            byte[] resposta = respostaCorpo.getBytes(StandardCharsets.UTF_8);
            troca.sendResponseHeaders(status.get(), resposta.length == 0 ? -1 : resposta.length);
            if (resposta.length > 0) {
                troca.getResponseBody().write(resposta);
            }
            troca.close();
        });
        servidor.start();
        endereco = URI.create("http://127.0.0.1:" + servidor.getAddress().getPort() + CAMINHO);
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private CanalDiscord canal() {
        return new CanalDiscord(endereco, mapper);
    }

    @Test
    void enviaJsonComMencoesDesligadas() throws Exception {
        canal().enviar("🔴 Pagamentos está fora do ar desde 14:32. Motivo: HTTP 503");
        assertEquals("application/json", tipos.get(0));
        JsonNode json = mapper.readTree(corpos.get(0));
        assertEquals("🔴 Pagamentos está fora do ar desde 14:32. Motivo: HTTP 503", json.get("content").asText());
        assertTrue(json.get("allowed_mentions").get("parse").isArray());
        assertEquals(0, json.get("allowed_mentions").get("parse").size());
    }

    @Test
    void neutralizaMarkdownEMencoesDosNomes() throws Exception {
        canal().enviar("🔴 *@everyone* <@123> [x](http://y) `c` está fora do ar");
        String conteudo = mapper.readTree(corpos.get(0)).get("content").asText();
        assertEquals("🔴 \\*@\u200Beveryone\\* \\<@\u200B123\\> \\[x\\]\\(http://y\\) \\`c\\` está fora do ar", conteudo);
    }

    @Test
    void limitaOTamanhoEQuebrasDeLinha() {
        String longo = CanalDiscord.neutralizar("a\nb" + "x".repeat(5000));
        assertTrue(longo.length() <= CanalDiscord.LIMITE_CONTEUDO + 1);
        assertFalse(longo.contains("\n"));
    }

    @Test
    void qualquer2xxEhSucesso() {
        status.set(200);
        respostaCorpo = "{}";
        canal().enviar("ok");
        status.set(204);
        respostaCorpo = "";
        canal().enviar("ok");
        assertEquals(2, corpos.size());
    }

    @Test
    void http429PedeAEsperaDoDiscord() {
        status.set(429);
        respostaCorpo = "{\"message\":\"You are being rate limited.\",\"retry_after\":1.5,\"global\":false}";
        var falha = assertThrows(FalhaDeEnvioException.class, () -> canal().enviar("x"));
        assertEquals(1_500, falha.esperaSugeridaMs());
    }

    @Test
    void esperaDo429TemTeto() {
        status.set(429);
        respostaCorpo = "{\"retry_after\":86400}";
        var falha = assertThrows(FalhaDeEnvioException.class, () -> canal().enviar("x"));
        assertEquals(CanalDiscord.ESPERA_MAXIMA_429_MS, falha.esperaSugeridaMs());
    }

    @Test
    void http429SemCorpoUtilUsaAEsperaCrescente() {
        status.set(429);
        respostaCorpo = "não é json";
        assertEquals(-1, assertThrows(FalhaDeEnvioException.class, () -> canal().enviar("x")).esperaSugeridaMs());
    }

    @Test
    void outrasFalhasFalhamSemEsperaPropria() {
        status.set(500);
        var falha = assertThrows(FalhaDeEnvioException.class, () -> canal().enviar("x"));
        assertEquals(-1, falha.esperaSugeridaMs());
        assertTrue(falha.getMessage().contains("500"));
    }

    @Test
    void oEnderecoNuncaApareceNasFalhas() {
        status.set(500);
        var recusada = assertThrows(FalhaDeEnvioException.class, () -> canal().enviar("x"));
        servidor.stop(0);
        var semServidor = assertThrows(FalhaDeEnvioException.class, () -> canal().enviar("x"));
        for (var falha : new FalhaDeEnvioException[] {recusada, semServidor}) {
            assertNull(falha.getCause());
            assertFalse(falha.toString().contains(TOKEN), falha.toString());
            assertFalse(falha.toString().contains("127.0.0.1"), falha.toString());
        }
    }

    @Test
    void aceitaSomenteHttps() {
        assertEquals(CanalDiscord.class,
                CanalDiscord.criar("https://discord.com/api/webhooks/1/" + TOKEN, mapper).getClass());
        for (String invalido : new String[] {"http://discord.com/api/webhooks/1/" + TOKEN, "ftp://x/" + TOKEN,
                "discord.com/api/webhooks/1/" + TOKEN, "https:///" + TOKEN, "https://exemplo com/" + TOKEN}) {
            var erro = assertThrows(IllegalStateException.class, () -> CanalDiscord.criar(invalido, mapper));
            assertTrue(erro.getMessage().contains("https"), erro.getMessage());
            assertFalse(erro.getMessage().contains(TOKEN), erro.getMessage());
        }
    }
}
