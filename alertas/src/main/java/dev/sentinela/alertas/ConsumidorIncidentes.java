package dev.sentinela.alertas;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sentinela.contratos.IncidenteEvento;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

/**
 * Consome o tópico {@code incidentes}, uma mensagem por vez e na ordem. O método bloqueante só
 * retorna depois de enviar e registrar o alerta, e é então que a mensagem é confirmada. Mensagem
 * inválida é registrada e pulada. Enquanto o Discord ou o banco estiverem fora, a mensagem fica
 * sem confirmação; por isso o limite de idade do conector está desligado (veja application.properties).
 */
@ApplicationScoped
public class ConsumidorIncidentes {

    private static final Logger LOG = Logger.getLogger(ConsumidorIncidentes.class);

    @Inject
    ObjectMapper mapper;

    @Inject
    ProcessadorAlerta processador;

    @Incoming("incidentes")
    @Blocking
    public void consumir(String conteudo) {
        IncidenteEvento evento = ler(conteudo);
        if (evento != null) {
            processador.processar(evento);
        }
    }

    private IncidenteEvento ler(String conteudo) {
        try {
            IncidenteEvento e = mapper.readValue(conteudo, IncidenteEvento.class);
            if (e == null || e.eventoId() == null || e.tipo() == null || e.sistemaNome() == null
                    || e.abertoEm() == null
                    || (e.tipo() == IncidenteEvento.Tipo.ENCERRADO && e.encerradoEm() == null)) {
                LOG.warnf("Incidente sem campos obrigatórios ignorado: %s", conteudo);
                return null;
            }
            return e;
        } catch (Exception e) {
            LOG.warnf("Mensagem inválida em incidentes ignorada (%s): %s", e.getClass().getSimpleName(), conteudo);
            return null;
        }
    }
}
