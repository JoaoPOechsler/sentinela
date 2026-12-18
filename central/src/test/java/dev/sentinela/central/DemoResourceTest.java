package dev.sentinela.central;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(DemoResourceTest.ComDemoSimulada.class)
class DemoResourceTest {

    private static final List<String> RECEBIDAS = new CopyOnWriteArrayList<>();
    private static volatile int statusDaDemo = 204;
    private static volatile long demoraMs = 0;
    private static final String PROPRIEDADE_PORTA = "sentinela.teste.demo.porta";
    private static HttpServer demo;

    /**
     * O perfil e o teste rodam em carregadores de classe diferentes e não compartilham campos
     * estáticos; a porta livre escolhida aqui passa para o teste por uma propriedade do sistema.
     */
    public static class ComDemoSimulada implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            // O Quarkus pode pedir as configurações mais de uma vez: a porta escolhida precisa ser a mesma.
            synchronized (System.getProperties()) {
                String porta = System.getProperty(PROPRIEDADE_PORTA);
                if (porta == null) {
                    try (var socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                        porta = String.valueOf(socket.getLocalPort());
                        System.setProperty(PROPRIEDADE_PORTA, porta);
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                }
                return Map.of("sentinela.demo.url", "http://127.0.0.1:" + porta + "/");
            }
        }
    }

    @BeforeAll
    static void iniciaDemo() {
        int porta = Integer.parseInt(System.getProperty(PROPRIEDADE_PORTA));
        try {
            var servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), porta), 0);
            servidor.createContext("/", troca -> {
                RECEBIDAS.add(troca.getRequestMethod() + " " + troca.getRequestURI().getPath());
                try {
                    Thread.sleep(demoraMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                troca.sendResponseHeaders(statusDaDemo, -1);
                troca.close();
            });
            servidor.start();
            demo = servidor;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @AfterAll
    static void para() {
        demo.stop(0);
    }

    @BeforeEach
    void zera() {
        RECEBIDAS.clear();
        statusDaDemo = 204;
        demoraMs = 0;
    }

    @Test
    void repassaDerrubarEReligar() {
        var sessao = LoginTeste.admin();

        sessao.post("/api/admin/demo/loja/derrubar").then().statusCode(204);
        sessao.post("/api/admin/demo/pagamentos/religar").then().statusCode(204);

        assertEquals(List.of("POST /sistemas/loja/derrubar", "POST /sistemas/pagamentos/religar"), RECEBIDAS);
    }

    @Test
    void recusaNomeEAcaoDesconhecidosSemChamarADemo() {
        var sessao = LoginTeste.admin();

        sessao.post("/api/admin/demo/qualquer/derrubar").then().statusCode(404);
        sessao.post("/api/admin/demo/..%2Fadmin/derrubar").then().statusCode(404);
        sessao.post("/api/admin/demo/loja/apagar").then().statusCode(400);

        assertTrue(RECEBIDAS.isEmpty(), RECEBIDAS.toString());
    }

    @Test
    void erroDaDemoViraBadGateway() {
        statusDaDemo = 500;

        LoginTeste.admin().post("/api/admin/demo/estoque/derrubar")
                .then().statusCode(502).body("mensagem", containsString("recusaram"));
        assertEquals(List.of("POST /sistemas/estoque/derrubar"), RECEBIDAS);
    }

    @Test
    void demoLentaViraBadGatewayDentroDoLimite() {
        demoraMs = 10_000;
        long inicio = System.nanoTime();

        LoginTeste.admin().post("/api/admin/demo/loja/derrubar")
                .then().statusCode(502).body("mensagem", containsString("inacessíveis"));

        assertEquals(List.of("POST /sistemas/loja/derrubar"), RECEBIDAS);
        assertTrue((System.nanoTime() - inicio) / 1_000_000 < 6_000, "o limite de tempo não foi respeitado");
    }

    @Test
    void semLoginNaoChamaADemo() {
        given().post("/api/admin/demo/loja/derrubar").then().statusCode(401);

        assertTrue(RECEBIDAS.isEmpty());
    }
}
