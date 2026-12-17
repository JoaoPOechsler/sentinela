package dev.sentinela.central.sistema;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/** Cadastra os sistemas simulados quando SENTINELA_DEMO=true e ainda não há nenhum sistema. */
@ApplicationScoped
public class CargaDemo {

    private static final Logger LOG = Logger.getLogger(CargaDemo.class);

    @ConfigProperty(name = "sentinela.demo")
    boolean ativa;

    @ConfigProperty(name = "sentinela.demo.url")
    String urlBase;

    @Inject
    SistemaService servico;

    @Transactional
    void aoIniciar(@Observes StartupEvent evento) {
        if (!ativa || Sistema.count() > 0) {
            return;
        }
        String base = urlBase.endsWith("/") ? urlBase.substring(0, urlBase.length() - 1) : urlBase;
        servico.criar("Loja", base + "/sistemas/loja");
        servico.criar("Pagamentos", base + "/sistemas/pagamentos");
        servico.criar("Estoque", base + "/sistemas/estoque");
        LOG.info("Sistemas de demonstração cadastrados");
    }
}
