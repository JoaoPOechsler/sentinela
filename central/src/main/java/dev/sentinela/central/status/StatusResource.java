package dev.sentinela.central.status;

import io.smallrye.mutiny.Multi;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.reactive.RestStreamElementType;

/** API pública e somente leitura do painel de status. */
@Path("/api/status")
public class StatusResource {

    @Inject
    StatusService servico;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Painel status() {
        return servico.painel();
    }

    /** Um painel ao conectar e outro a cada cálculo (2 s), compartilhado por todas as conexões. */
    @GET
    @Path("ao-vivo")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.APPLICATION_JSON)
    public Multi<Painel> aoVivo() {
        return servico.aoVivo();
    }
}
