package dev.sentinela.central.web;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Derruba e religa os sistemas de demonstração. Só aceita nomes e ações conhecidos, para que a
 * central não vire um caminho até endereços arbitrários.
 */
@Path("/api/admin/demo/{nome}/{acao}")
@RolesAllowed("admin")
@Produces(MediaType.APPLICATION_JSON)
public class DemoResource {

    private static final Logger LOG = Logger.getLogger(DemoResource.class);
    static final Set<String> NOMES = Set.of("loja", "pagamentos", "estoque");
    static final Set<String> ACOES = Set.of("derrubar", "religar");
    private static final Duration LIMITE = Duration.ofSeconds(3);

    private static final HttpClient CLIENTE = HttpClient.newBuilder().connectTimeout(LIMITE).build();

    @ConfigProperty(name = "sentinela.demo.url")
    String urlBase;

    @POST
    public Response alterar(@PathParam("nome") String nome, @PathParam("acao") String acao) {
        if (!NOMES.contains(nome)) {
            return mensagem(Response.Status.NOT_FOUND, "Sistema de demonstração desconhecido");
        }
        if (!ACOES.contains(acao)) {
            return mensagem(Response.Status.BAD_REQUEST, "Ação inválida: use derrubar ou religar");
        }
        String base = urlBase.endsWith("/") ? urlBase.substring(0, urlBase.length() - 1) : urlBase;
        try {
            var requisicao = HttpRequest.newBuilder(URI.create(base + "/sistemas/" + nome + "/" + acao))
                    .timeout(LIMITE).POST(HttpRequest.BodyPublishers.noBody()).build();
            var resposta = CLIENTE.send(requisicao, HttpResponse.BodyHandlers.discarding());
            if (resposta.statusCode() / 100 != 2) {
                LOG.warnf("Sistemas de demonstração responderam %d para %s/%s", resposta.statusCode(), nome, acao);
                return mensagem(Response.Status.BAD_GATEWAY, "Os sistemas de demonstração recusaram o pedido");
            }
            return Response.noContent().build();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warnf("Sistemas de demonstração inacessíveis: %s", e.toString());
            return mensagem(Response.Status.BAD_GATEWAY, "Os sistemas de demonstração estão inacessíveis");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return mensagem(Response.Status.BAD_GATEWAY, "O pedido aos sistemas de demonstração foi interrompido");
        }
    }

    private static Response mensagem(Response.Status status, String texto) {
        return Response.status(status).entity(Map.of("mensagem", texto)).build();
    }
}
