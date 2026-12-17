package dev.sentinela.verificador;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sentinela.contratos.AlvoEvento;
import io.smallrye.reactive.messaging.kafka.api.IncomingKafkaRecordMetadata;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.concurrent.CompletionStage;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.jboss.logging.Logger;

/** Lê o tópico {@code alvos}; mensagem inválida é registrada no log e o consumo continua. */
@ApplicationScoped
public class ConsumidorAlvos {

    private static final Logger LOG = Logger.getLogger(ConsumidorAlvos.class);

    @Inject
    RegistroAlvos registro;

    @Inject
    ObjectMapper json;

    @Incoming("alvos")
    public CompletionStage<Void> consumir(Message<String> mensagem) {
        try {
            String chave = mensagem.getMetadata(IncomingKafkaRecordMetadata.class)
                    .map(m -> (String) m.getKey())
                    .orElse(null);
            aplicar(chave, mensagem.getPayload());
        } catch (Exception e) {
            LOG.errorf(e, "Mensagem inválida em alvos ignorada: %s", mensagem.getPayload());
        }
        return mensagem.ack();
    }

    private void aplicar(String chave, String corpo) throws Exception {
        if (corpo == null) {
            if (chave == null) {
                throw new IllegalArgumentException("remoção sem chave");
            }
            registro.aplicar(chave, null);
            return;
        }
        AlvoEvento alvo = json.readValue(corpo, AlvoEvento.class);
        if (alvo == null || alvo.id() == null || alvo.url() == null) {
            throw new IllegalArgumentException("alvo sem id ou url");
        }
        registro.aplicar(chave != null ? chave : alvo.id(), alvo);
    }
}
