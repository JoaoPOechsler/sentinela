package dev.sentinela.central;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.sentinela.central.resultado.Resultado;
import dev.sentinela.central.sistema.Sistema;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PaginasTest {

    @TestHTTPResource("/api/status/ao-vivo")
    URL aoVivo;

    private static String criaSistemaNoBanco(String nome, String url) {
        return QuarkusTransaction.requiringNew().call(() -> {
            var s = new Sistema();
            s.id = UUID.randomUUID().toString();
            s.nome = nome;
            s.url = url;
            s.persist();
            return s.id;
        });
    }

    private static String corpo(String caminho) {
        return given().get(caminho).then().statusCode(200).extract().asString();
    }

    @Test
    void atributoHiddenEscondeQualquerElemento() {
        // "Cancelar edição" é um botão com hidden; a regra de botões (display) não pode mostrá-lo
        assertTrue(corpo("/estilo.css").contains("[hidden] { display: none !important; }"));
    }

    @Test
    void tempoForaSemRepetirDesdeEHa() throws Exception {
        // O tempo relativo já começa com "há": o texto fica "fora há 2 min", não "fora desde há 2 min"
        assertFalse(corpo("/status.js").contains("fora desde"));
        try (var modelo = getClass().getResourceAsStream("/templates/status.html")) {
            assertFalse(new String(modelo.readAllBytes(), StandardCharsets.UTF_8).contains("fora desde"));
        }
    }

    @Test
    void statusEhPublicoEAdminExigeLogin() {
        given().get("/").then().statusCode(200).body(containsString("SENTINELA"));
        given().get("/login").then().statusCode(200).body(containsString("j_security_check"));
        given().get("/api/status").then().statusCode(200).body(containsString("sistemas"));
        given().get("/q/metrics").then().statusCode(200);
        given().get("/estilo.css").then().statusCode(200);
        given().get("/status.js").then().statusCode(200);

        var semLogin = given().redirects().follow(false).get("/admin");
        assertEquals(302, semLogin.statusCode());
        assertTrue(semLogin.header("Location").contains("/login"), semLogin.header("Location"));
        given().get("/api/admin/sistemas").then().statusCode(401);
        given().post("/api/admin/demo/loja/derrubar").then().statusCode(401);

        LoginTeste.admin().get("/admin").then().statusCode(200).body(containsString("Administração"));
    }

    @Test
    void paginaDeLoginMostraErroEmPortugues() {
        given().get("/login").then().body(not(containsString("incorretos")));
        given().get("/login?erro").then().statusCode(200).body(containsString("Usuário ou senha incorretos"));
    }

    @Test
    void sairApagaACredencial() {
        var resposta = LoginTeste.admin().redirects().follow(false).post("/sair");

        assertEquals(303, resposta.statusCode());
        assertTrue(resposta.header("Location").endsWith("/login"), resposta.header("Location"));
        String cookie = resposta.headers().getValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("quarkus-credential=")).findFirst().orElseThrow();
        assertTrue(cookie.contains("Max-Age=0") || cookie.contains("Expires=Thu, 01 Jan 1970"), cookie);
    }

    @Test
    void nomeDoSistemaEhEscapado() {
        String nome = "<script>alert(1)</script>" + UUID.randomUUID();
        criaSistemaNoBanco(nome, "http://exemplo.local");

        await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
            String html = corpo("/");
            assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"), "nome não aparece escapado");
            assertFalse(html.contains("<script>alert(1)"), "nome virou HTML");
        });
    }

    @Test
    void statusNaoExpoeUrl() {
        String nome = "Sigiloso " + UUID.randomUUID();
        criaSistemaNoBanco(nome, "http://segredo-interno.exemplo.local/saude");

        await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
            String json = corpo("/api/status");
            assertTrue(json.contains(nome), "sistema ainda não apareceu");
            assertFalse(json.contains("segredo-interno"), json);
            assertFalse(corpo("/").contains("segredo-interno"));
        });
    }

    @Test
    void metricasSomemComSistemaRemovido() {
        var sessao = LoginTeste.admin();
        String nome = "Efemero " + UUID.randomUUID();
        String id = sessao.body("{\"nome\":\"" + nome + "\",\"url\":\"http://exemplo.local\"}")
                .post("/api/admin/sistemas").then().statusCode(201).extract().path("id");
        String serie = "sistema=\"" + nome + "\"";

        await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
            String metricas = corpo("/q/metrics");
            assertTrue(metricas.contains("sentinela_sistema_estado{" + serie), "série do estado ausente");
            assertTrue(metricas.contains("sentinela_incidentes_abertos"));
        });
        String metricas = corpo("/q/metrics");
        assertTrue(metricas.matches("(?s).*sentinela_sistema_estado\\{[^}]*" + serie + "[^}]*\\} -1\\.0.*"),
                "sem resultados, o estado deve ser -1");
        assertFalse(metricas.contains("sentinela_tempo_resposta_ms{" + serie), "tempo sem valor não deve existir");
        assertFalse(metricas.contains("sentinela_disponibilidade_24h{" + serie),
                "disponibilidade sem valor não deve existir");
        assertFalse(metricas.lines().anyMatch(l -> l.startsWith("sentinela_") && l.endsWith("NaN")), "há NaN");

        sessao.delete("/api/admin/sistemas/" + id).then().statusCode(204);

        await().atMost(Duration.ofSeconds(8)).untilAsserted(
                () -> assertFalse(corpo("/q/metrics").contains(serie), "a série do sistema removido continua"));
    }

    @Test
    void tempoEDisponibilidadeSoExistemComValor() {
        String nome = "Medido " + UUID.randomUUID();
        QuarkusTransaction.requiringNew().run(() -> {
            var s = new Sistema();
            s.id = UUID.randomUUID().toString();
            s.nome = nome;
            s.url = "http://exemplo.local";
            s.ultimoResultadoEm = Instant.now();
            s.ultimoSucesso = true;
            s.ultimoTempoMs = 77L;
            s.persist();
            var r = new Resultado();
            r.eventoId = UUID.randomUUID().toString();
            r.sistemaId = s.id;
            r.verificadoEm = Instant.now();
            r.sucesso = true;
            r.tempoMs = 77;
            r.persist();
        });
        String serie = "sistema=\"" + nome + "\"";

        await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
            String metricas = corpo("/q/metrics");
            assertTrue(metricas.contains("sentinela_tempo_resposta_ms{" + serie + "} 77.0"), "tempo ausente");
            assertTrue(metricas.contains("sentinela_disponibilidade_24h{" + serie + "} 100.0"), "disponibilidade ausente");
            assertTrue(metricas.contains("sentinela_sistema_estado{" + serie + "} 1.0"), "estado ausente");
        });
    }

    @Test
    void aoVivoEnviaOPainelEmEventoSse() throws Exception {
        var conexao = aoVivo.openConnection();
        conexao.setReadTimeout(8000);
        conexao.setRequestProperty("Accept", "text/event-stream");
        try (var leitor = new BufferedReader(new InputStreamReader(conexao.getInputStream(), StandardCharsets.UTF_8))) {
            assertTrue(conexao.getContentType().startsWith("text/event-stream"), conexao.getContentType());
            String linha;
            do {
                linha = leitor.readLine();
            } while (linha != null && !linha.startsWith("data:"));
            assertTrue(linha != null && linha.contains("\"sistemas\""), linha);
        }
    }
}
