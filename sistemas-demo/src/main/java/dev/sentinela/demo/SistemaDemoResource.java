package dev.sentinela.demo;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Sistemas simulados para demonstração: respondem 200 ou 503 conforme o estado em memória. */
@Path("/sistemas/{nome}")
public class SistemaDemoResource {

    private static final Map<String, Boolean> NO_AR = new ConcurrentHashMap<>(Map.of(
            "loja", true,
            "pagamentos", true,
            "estoque", true));

    @GET
    public Response consultar(@PathParam("nome") String nome) throws InterruptedException {
        var noAr = estado(nome);
        Thread.sleep(ThreadLocalRandom.current().nextLong(20, 151));
        return Response.status(noAr ? 200 : 503).entity(noAr ? "ok" : "indisponivel").build();
    }

    @POST
    @Path("derrubar")
    public Response derrubar(@PathParam("nome") String nome) {
        estado(nome);
        NO_AR.put(nome, false);
        return Response.noContent().build();
    }

    @POST
    @Path("religar")
    public Response religar(@PathParam("nome") String nome) {
        estado(nome);
        NO_AR.put(nome, true);
        return Response.noContent().build();
    }

    private static boolean estado(String nome) {
        var noAr = NO_AR.get(nome);
        if (noAr == null) {
            throw new NotFoundException("Sistema desconhecido: " + nome);
        }
        return noAr;
    }
}
