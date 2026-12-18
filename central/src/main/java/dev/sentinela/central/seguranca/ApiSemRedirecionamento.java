package dev.sentinela.central.seguranca;

import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * Faz chamadas a {@code /api/} sem login responderem 401, em vez do redirecionamento para a página
 * de login que o formulário usa para navegadores. Não autentica ninguém: só decide o desafio, e
 * tem prioridade sobre o formulário, que continua cuidando das demais páginas e do login.
 */
@ApplicationScoped
public class ApiSemRedirecionamento implements HttpAuthenticationMechanism {

    @Override
    public Uni<SecurityIdentity> authenticate(RoutingContext contexto, IdentityProviderManager gerente) {
        return Uni.createFrom().nullItem();
    }

    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext contexto) {
        if (contexto.normalizedPath().startsWith("/api/")) {
            return Uni.createFrom().item(new ChallengeData(401));
        }
        return Uni.createFrom().nullItem();
    }

    @Override
    public int getPriority() {
        return HttpAuthenticationMechanism.DEFAULT_PRIORITY + 1000;
    }
}
