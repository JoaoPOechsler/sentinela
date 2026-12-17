package dev.sentinela.central.sistema;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

@Path("/api/admin/sistemas")
@RolesAllowed("admin")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class SistemaResource {

    public record Entrada(String nome, String url) {
    }

    @Inject
    SistemaService servico;

    @GET
    public List<Sistema> listar() {
        return servico.listar();
    }

    @POST
    public Response criar(Entrada entrada) {
        Sistema sistema = servico.criar(entrada == null ? null : entrada.nome(),
                entrada == null ? null : entrada.url());
        return Response.created(URI.create("/api/admin/sistemas/" + sistema.id)).entity(sistema).build();
    }

    @PUT
    @Path("{id}")
    public Sistema atualizar(@PathParam("id") String id, Entrada entrada) {
        return servico.atualizar(id, entrada == null ? null : entrada.nome(),
                entrada == null ? null : entrada.url());
    }

    @DELETE
    @Path("{id}")
    public Response remover(@PathParam("id") String id) {
        servico.remover(id);
        return Response.noContent().build();
    }

    @ServerExceptionMapper
    public Response requisicaoInvalida(RequisicaoInvalidaException e) {
        return Response.status(Response.Status.BAD_REQUEST).entity(Map.of("mensagem", e.getMessage())).build();
    }

    @ServerExceptionMapper
    public Response naoEncontrado(SistemaNaoEncontradoException e) {
        return Response.status(Response.Status.NOT_FOUND).entity(Map.of("mensagem", e.getMessage())).build();
    }
}
