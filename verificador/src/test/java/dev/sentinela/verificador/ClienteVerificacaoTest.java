package dev.sentinela.verificador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import dev.sentinela.contratos.AlvoEvento;
import dev.sentinela.contratos.ResultadoEvento;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClienteVerificacaoTest {

    private HttpServer servidor;
    private final ClienteVerificacao cliente = new ClienteVerificacao();

    @BeforeEach
    void iniciaServidor() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/ok", t -> responder(t, 200));
        servidor.createContext("/redireciona", t -> {
            t.getResponseHeaders().add("Location", "/erro");
            responder(t, 302);
        });
        servidor.createContext("/erro", t -> responder(t, 500));
        servidor.createContext("/lento", t -> {
            dormir(7000);
            responder(t, 200);
        });
        servidor.createContext("/corpo-travado", t -> {
            try {
                t.sendResponseHeaders(200, 100);
                t.getResponseBody().write("x".getBytes());
                t.getResponseBody().flush();
            } catch (IOException e) {
                return;
            }
            dormir(7000);
            t.close();
        });
        servidor.start();
    }

    @AfterEach
    void paraServidor() {
        servidor.stop(0);
    }

    private static void responder(com.sun.net.httpserver.HttpExchange t, int status) throws IOException {
        t.sendResponseHeaders(status, -1);
        t.close();
    }

    private static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private AlvoEvento alvo(String caminho) {
        return new AlvoEvento("s1", "Sistema", "http://127.0.0.1:" + servidor.getAddress().getPort() + caminho);
    }

    @Test
    void status200EhSucesso() {
        ResultadoEvento r = cliente.verificar(alvo("/ok"));
        assertTrue(r.sucesso());
        assertEquals(200, r.statusHttp());
        assertNull(r.erro());
        assertEquals("s1", r.sistemaId());
        assertNotNull(r.eventoId());
        assertNotNull(r.verificadoEm());
    }

    @Test
    void status302EhSucesso() {
        ResultadoEvento r = cliente.verificar(alvo("/redireciona"));
        assertTrue(r.sucesso());
        assertEquals(302, r.statusHttp());
    }

    @Test
    void status500EhFalha() {
        ResultadoEvento r = cliente.verificar(alvo("/erro"));
        assertFalse(r.sucesso());
        assertEquals(500, r.statusHttp());
        assertNotNull(r.erro());
    }

    @Test
    void conexaoRecusadaEhFalha() throws IOException {
        int porta;
        try (ServerSocket s = new ServerSocket(0)) {
            porta = s.getLocalPort();
        }
        ResultadoEvento r = cliente.verificar(new AlvoEvento("s1", "Sistema", "http://127.0.0.1:" + porta + "/"));
        assertFalse(r.sucesso());
        assertNull(r.statusHttp());
        assertNotNull(r.erro());
    }

    @Test
    void hostInexistenteEhFalha() {
        ResultadoEvento r = cliente.verificar(new AlvoEvento("s1", "Sistema", "http://nao-existe.invalid/"));
        assertFalse(r.sucesso());
        assertNull(r.statusHttp());
        assertNotNull(r.erro());
    }

    @Test
    void urlInvalidaEhFalha() {
        ResultadoEvento r = cliente.verificar(new AlvoEvento("s1", "Sistema", "isto não é url"));
        assertFalse(r.sucesso());
        assertNull(r.statusHttp());
        assertNotNull(r.erro());
    }

    @Test
    void respostaLentaEhFalha() {
        long inicio = System.nanoTime();
        ResultadoEvento r = cliente.verificar(alvo("/lento"));
        long ms = (System.nanoTime() - inicio) / 1_000_000;
        assertFalse(r.sucesso());
        assertNull(r.statusHttp());
        assertNotNull(r.erro());
        assertTrue(ms < 6000, "demorou " + ms + " ms");
    }

    @Test
    void corpoTravadoEhFalhaDentroDoLimite() {
        long inicio = System.nanoTime();
        ResultadoEvento r = cliente.verificar(alvo("/corpo-travado"));
        long ms = (System.nanoTime() - inicio) / 1_000_000;
        assertFalse(r.sucesso());
        assertTrue(ms < 6000, "demorou " + ms + " ms");
    }

    @Test
    void cadaVerificacaoTemEventoIdNovo() {
        assertNotEquals(cliente.verificar(alvo("/ok")).eventoId(), cliente.verificar(alvo("/ok")).eventoId());
    }
}
