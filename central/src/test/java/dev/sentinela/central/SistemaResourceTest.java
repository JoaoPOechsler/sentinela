package dev.sentinela.central;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.in;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.sentinela.central.sistema.Sistema;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

@QuarkusTest
class SistemaResourceTest {

    private static String nomeUnico() {
        return "Sistema " + UUID.randomUUID();
    }

    private static String corpo(String nome, String url) {
        return "{\"nome\":" + (nome == null ? "null" : "\"" + nome + "\"")
                + ",\"url\":" + (url == null ? "null" : "\"" + url + "\"") + "}";
    }

    private static RequestSpecification admin() {
        String cookie = given().redirects().follow(false)
                .contentType(ContentType.URLENC)
                .formParam("j_username", "admin")
                .formParam("j_password", "senha-de-teste")
                .post("/j_security_check")
                .then().statusCode(302)
                .extract().cookie("quarkus-credential");
        return given().cookie("quarkus-credential", cookie).contentType(ContentType.JSON);
    }

    private static String cria(RequestSpecification sessao, String nome, String url) {
        return sessao.body(corpo(nome, url)).post("/api/admin/sistemas")
                .then().statusCode(201).extract().path("id");
    }

    private static long contaPorNome(String nome) {
        return QuarkusTransaction.requiringNew().call(() -> Sistema.count("nome", nome));
    }

    @Test
    void semLoginNaoCadastra() {
        String nome = nomeUnico();

        var resposta = given().redirects().follow(false).contentType(ContentType.JSON)
                .body(corpo(nome, "http://exemplo.local")).post("/api/admin/sistemas");

        resposta.then().statusCode(in(List.of(401, 302)));
        if (resposta.statusCode() == 302) {
            assertTrue(resposta.header("Location").contains("/login"), resposta.header("Location"));
        }
        assertEquals(0, contaPorNome(nome));

        String existente = nomeUnico();
        String id = cria(admin(), existente, "http://exemplo.local");
        given().redirects().follow(false).delete("/api/admin/sistemas/" + id)
                .then().statusCode(in(List.of(401, 302)));
        assertEquals(1, contaPorNome(existente));
    }

    @Test
    void loginUsaCookieHttpOnlyComSameSiteStrict() {
        String cabecalho = given().redirects().follow(false)
                .contentType(ContentType.URLENC)
                .formParam("j_username", "admin")
                .formParam("j_password", "senha-de-teste")
                .post("/j_security_check")
                .then().statusCode(302)
                .extract().header("Set-Cookie");

        assertTrue(cabecalho.toLowerCase().contains("httponly"), cabecalho);
        assertTrue(cabecalho.toLowerCase().contains("samesite=strict"), cabecalho);
    }

    @Test
    void senhaErradaNaoEntra() {
        var resposta = given().redirects().follow(false)
                .contentType(ContentType.URLENC)
                .formParam("j_username", "admin")
                .formParam("j_password", "errada")
                .post("/j_security_check");

        assertNull(resposta.cookie("quarkus-credential"));
    }

    @Test
    void cadastraSistema() {
        String nome = nomeUnico();

        String id = cria(admin(), nome, "http://exemplo.local/saude");

        var lidos = KafkaTeste.ler("alvos", id, 1, Duration.ofSeconds(20));
        assertEquals(1, lidos.size());
        assertEquals("{\"id\":\"" + id + "\",\"nome\":\"" + nome + "\",\"url\":\"http://exemplo.local/saude\"}",
                lidos.get(0).value());
        admin().get("/api/admin/sistemas").then().statusCode(200).body("id", hasItem(id));
    }

    @Test
    void recusaUrlInvalida() {
        var sessao = admin();
        for (String url : new String[] {"ftp://x", "javascript:alert(1)", "", "   ", "http://", "/relativa", null,
                "http://" + "a".repeat(2050)}) {
            String nome = nomeUnico();
            sessao.body(corpo(nome, url)).post("/api/admin/sistemas")
                    .then().statusCode(400).body("mensagem", containsString("URL"));
            assertEquals(0, contaPorNome(nome));
        }
    }

    @Test
    void recusaNomeInvalido() {
        var sessao = admin();
        for (String nome : new String[] {"", "  ", null, "n".repeat(101)}) {
            sessao.body(corpo(nome, "http://exemplo.local")).post("/api/admin/sistemas")
                    .then().statusCode(400).body("mensagem", containsString("nome"));
        }
    }

    @Test
    void recusaNomeRepetido() {
        var sessao = admin();
        String nome = nomeUnico();
        cria(sessao, nome, "http://exemplo.local");

        sessao.body(corpo(nome, "http://outro.local")).post("/api/admin/sistemas")
                .then().statusCode(400).body("mensagem", equalTo("Já existe um sistema com esse nome"));
        assertEquals(1, contaPorNome(nome));
    }

    @Test
    void nomeRepetidoEmRequisicoesSimultaneas() throws Exception {
        int n = 6;
        String disputado = nomeUnico();
        var largada = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<Integer>> respostas = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                respostas.add(pool.submit(() -> {
                    var sessao = admin();
                    largada.await();
                    return sessao.body(corpo(disputado, "http://x.local")).post("/api/admin/sistemas").statusCode();
                }));
            }
            largada.countDown();
            int criados = 0;
            int recusados = 0;
            for (var resposta : respostas) {
                int status = resposta.get();
                if (status == 201) {
                    criados++;
                } else if (status == 400) {
                    recusados++;
                }
            }
            assertEquals(1, criados);
            assertEquals(n - 1, recusados);
            assertEquals(1, contaPorNome(disputado));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void atualizaPublicaAlvoNovo() {
        var sessao = admin();
        String id = cria(sessao, nomeUnico(), "http://exemplo.local");
        String novoNome = nomeUnico();

        sessao.body(corpo(novoNome, "https://novo.local/ok")).put("/api/admin/sistemas/" + id)
                .then().statusCode(200).body("nome", equalTo(novoNome));

        var lidos = KafkaTeste.ler("alvos", id, 2, Duration.ofSeconds(20));
        assertEquals(2, lidos.size());
        assertEquals("{\"id\":\"" + id + "\",\"nome\":\"" + novoNome + "\",\"url\":\"https://novo.local/ok\"}",
                lidos.get(1).value());
    }

    @Test
    void atualizaMantendoOProprioNomeMasNaoOutroNome() {
        var sessao = admin();
        String nomeA = nomeUnico();
        String idA = cria(sessao, nomeA, "http://a.local");
        String nomeB = nomeUnico();
        cria(sessao, nomeB, "http://b.local");

        sessao.body(corpo(nomeA, "http://a2.local")).put("/api/admin/sistemas/" + idA)
                .then().statusCode(200);
        sessao.body(corpo(nomeB, "http://a2.local")).put("/api/admin/sistemas/" + idA)
                .then().statusCode(400).body("mensagem", equalTo("Já existe um sistema com esse nome"));
        sessao.body(corpo(nomeA, "ftp://a")).put("/api/admin/sistemas/" + idA)
                .then().statusCode(400);
    }

    @Test
    void sistemaInexistenteDa404() {
        var sessao = admin();
        sessao.body(corpo("x", "http://x.local")).put("/api/admin/sistemas/nao-existe").then().statusCode(404);
        sessao.delete("/api/admin/sistemas/nao-existe").then().statusCode(404);
    }

    @Test
    void remocaoPublicaValorNulo() {
        var sessao = admin();
        String nome = nomeUnico();
        String id = cria(sessao, nome, "http://exemplo.local");

        sessao.delete("/api/admin/sistemas/" + id).then().statusCode(204);

        assertEquals(0, contaPorNome(nome));
        var lidos = KafkaTeste.ler("alvos", id, 2, Duration.ofSeconds(20));
        assertEquals(2, lidos.size());
        assertNull(lidos.get(1).value());
    }
}
