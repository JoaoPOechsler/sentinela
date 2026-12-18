package dev.sentinela.central.web;

import dev.sentinela.central.status.Estado;
import dev.sentinela.central.status.Painel;
import dev.sentinela.central.status.StatusService;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.vertx.http.runtime.security.FormAuthenticationMechanism;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.net.URI;
import java.time.ZoneId;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Páginas HTML: status (pública), login e administração (exige login). */
@Path("/")
@Produces(MediaType.TEXT_HTML)
public class PaginasResource {

    @Inject
    Template status;

    @Inject
    Template login;

    @Inject
    Template admin;

    @Inject
    StatusService servico;

    /** Fuso em que a página mostra horários; o servidor só o repassa. */
    @ConfigProperty(name = "sentinela.fuso", defaultValue = "America/Sao_Paulo")
    String fuso;

    @PostConstruct
    void validar() {
        ZoneId.of(fuso);
    }

    @GET
    public TemplateInstance inicio() {
        Painel painel = servico.painel();
        long noAr = painel.sistemas().stream().filter(s -> s.estado() == Estado.NO_AR).count();
        return status.data("painel", painel).data("noAr", noAr).data("fuso", fuso);
    }

    @GET
    @Path("login")
    public TemplateInstance entrar(@Context UriInfo uri) {
        return login.data("comErro", uri.getQueryParameters().containsKey("erro"));
    }

    @GET
    @Path("admin")
    @RolesAllowed("admin")
    public TemplateInstance administracao() {
        return admin.data("fuso", fuso);
    }

    /** Encerra a sessão apagando o cookie de credencial e volta para o login. */
    @POST
    @Path("sair")
    public Response sair(RoutingContext contexto) {
        FormAuthenticationMechanism.logout(contexto);
        return Response.seeOther(URI.create("/login")).build();
    }
}
