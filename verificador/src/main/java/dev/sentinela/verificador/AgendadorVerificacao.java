package dev.sentinela.verificador;

import dev.sentinela.contratos.AlvoEvento;
import dev.sentinela.contratos.ResultadoEvento;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.reactive.messaging.kafka.api.OutgoingKafkaRecordMetadata;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.eclipse.microprofile.reactive.messaging.Metadata;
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

    // O buffer é só uma folga: cada sistema tem no máximo um resultado pendente (ver emAndamento),
    // então a memória fica limitada ao número de sistemas mesmo com o Kafka fora do ar.
    @Inject
    @Channel("resultados")
    @OnOverflow(value = OnOverflow.Strategy.BUFFER, bufferSize = 1024)
    Emitter<ResultadoEvento> emissor;

    /**
     * Sistemas com verificação ou publicação pendente. Só é liberado quando o resultado é confirmado
     * ou rejeitado pelo Kafka (ou em qualquer exceção), nunca antes; assim nada se acumula por sistema.
     */
    private final Set<String> emAndamento = ConcurrentHashMap.newKeySet();

    @Scheduled(every = "${sentinela.intervalo:15s}", skipExecutionIf = AplicacaoPronta.class,
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void verificarTodos() {
        for (AlvoEvento alvo : registro.todos()) {
            if (!emAndamento.add(alvo.id())) {
                LOG.debugf("Verificação ou publicação anterior de %s ainda pendente; ciclo ignorado", alvo.id());
                continue;
            }
            Thread.ofVirtual().name("verificacao-" + alvo.id()).start(() -> verificarEPublicar(alvo));
        }
    }

    private void verificarEPublicar(AlvoEvento alvo) {
        try {
            ResultadoEvento resultado = cliente.verificar(alvo);
            var metadados = Metadata.of(OutgoingKafkaRecordMetadata.<String>builder().withKey(alvo.id()).build());
            emissor.send(Message.of(resultado, metadados,
                    () -> {
                        emAndamento.remove(alvo.id());
                        return CompletableFuture.completedStage(null);
                    },
                    causa -> {
                        // resultado antigo não tem valor: descarta, registra e deixa o próximo ciclo tentar
                        LOG.warnf(causa, "Resultado de %s descartado: Kafka não confirmou a publicação", alvo.id());
                        emAndamento.remove(alvo.id());
                        return CompletableFuture.completedStage(null);
                    }));
        } catch (RuntimeException e) {
            LOG.errorf(e, "Falha ao verificar ou publicar resultado de %s", alvo.id());
            emAndamento.remove(alvo.id());
        }
    }
}
