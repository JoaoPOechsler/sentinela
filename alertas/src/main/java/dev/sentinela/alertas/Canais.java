package dev.sentinela.alertas;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/** Escolhe o canal: Discord se houver webhook configurado, senão o log. Valida o webhook na partida. */
public class Canais {

    private static final Logger LOG = Logger.getLogger(Canais.class);

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = "alertas.discord.webhook-url")
    Optional<String> webhook;

    @Produces
    @Singleton
    CanalAlerta canal() {
        if (webhook.filter(w -> !w.isBlank()).isPresent()) {
            LOG.info("Alertas serão enviados ao Discord");
            return CanalDiscord.criar(webhook.get(), mapper);
        }
        LOG.info("DISCORD_WEBHOOK_URL não configurada; os alertas serão escritos no log");
        return new CanalLog();
    }

    /** Receber o canal como parâmetro força a criação (e a validação) já na partida. */
    void validarNaPartida(@Observes StartupEvent evento, CanalAlerta canal) {
    }
}
