package dev.sentinela.verificador;

import dev.sentinela.contratos.AlvoEvento;
import dev.sentinela.contratos.ResultadoEvento;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.reactive.messaging.kafka.api.OutgoingKafkaRecordMetadata;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.eclipse.microprofile.reactive.messaging.OnOverflow;
import org.jboss.logging.Logger;

/** A cada ciclo verifica todos os sistemas, cada um em sua própria thread virtual. */
@ApplicationScoped
public class AgendadorVerificacao {

    private static final Logger LOG = Logger.getLogger(AgendadorVerificacao.class);

    @Inject
    RegistroAlvos registro;

    @Inject
    ClienteVerificacao cliente;

    @Inject
    @Channel("resultados")
    @OnOverflow(OnOverflow.Strategy.UNBOUNDED_BUFFER)
    Emitter<ResultadoEvento> emissor;

    /** Sistemas com verificação em andamento; evita acumular trabalho para o mesmo sistema. */
    private final Set<String> emAndamento = ConcurrentHashMap.newKeySet();

    // o atraso inicial dá tempo de a ligação do emissor ao canal ser concluída na partida
    @Scheduled(every = "${sentinela.intervalo:15s}", delayed = "2s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void verificarTodos() {
        for (AlvoEvento alvo : registro.todos()) {
            if (!emAndamento.add(alvo.id())) {
                LOG.debugf("Verificação anterior de %s ainda em andamento; ciclo ignorado", alvo.id());
                continue;
            }
            Thread.ofVirtual().name("verificacao-" + alvo.id()).start(() -> verificarEPublicar(alvo));
        }
    }

    private void verificarEPublicar(AlvoEvento alvo) {
        try {
            ResultadoEvento resultado = cliente.verificar(alvo);
            emissor.send(Message.of(resultado).addMetadata(
                    OutgoingKafkaRecordMetadata.<String>builder().withKey(alvo.id()).build()));
        } catch (RuntimeException e) {
            LOG.errorf(e, "Falha ao verificar ou publicar resultado de %s", alvo.id());
        } finally {
            emAndamento.remove(alvo.id());
        }
    }
}
