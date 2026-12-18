package dev.sentinela.central.status;

import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.jboss.logging.Logger;

/**
 * Mantém o painel de status. Um único cálculo a cada 2 s atende todas as conexões ao vivo, a página
 * e as métricas; as leituras devolvem o último painel, sem consultar o banco. Se o cálculo falha, ou
 * o último painel passa de {@link #IDADE_MAXIMA}, o painel sai marcado como desatualizado.
 */
@ApplicationScoped
public class StatusService {

    private static final Logger LOG = Logger.getLogger(StatusService.class);
    static final Duration IDADE_MAXIMA = Duration.ofSeconds(6);

    @Inject
    Clock relogio;

    @Inject
    CalculoPainel calculo;

    @Inject
    MetricasStatus metricas;

    private final BroadcastProcessor<Painel> transmissor = BroadcastProcessor.create();
    private volatile Painel atual;
    private volatile int incidentesAbertos;
    private volatile boolean emFalha;

    void aoIniciar(@Observes StartupEvent evento) {
        tentarAtualizar();
    }

    /**
     * Último painel calculado, nunca consulta o banco (pode rodar na thread de IO). Antes do primeiro
     * cálculo bem-sucedido, devolve um painel vazio e desatualizado.
     */
    public Painel painel() {
        Painel painel = atual;
        if (painel == null) {
            return new Painel(List.of(), List.of(), null, true);
        }
        if (!painel.desatualizado() && Duration.between(painel.calculadoEm(), relogio.instant())
                .compareTo(IDADE_MAXIMA) > 0) {
            return painel.comoDesatualizado();
        }
        return painel;
    }

    /** Fluxo ao vivo: entrega o painel atual ao assinar e depois cada novo cálculo. */
    public Multi<Painel> aoVivo() {
        return Multi.createBy().concatenating().streams(
                Multi.createFrom().deferred(() -> Multi.createFrom().item(painel())), transmissor);
    }

    @Scheduled(every = "2s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP, identity = "atualiza-painel")
    void atualizarPeriodicamente() {
        tentarAtualizar();
    }

    /**
     * Calcula e publica o painel. Se falhar, publica o último painel como desatualizado; a queda e a
     * volta são registradas uma vez cada, sem repetir o erro a cada tentativa.
     */
    public synchronized void tentarAtualizar() {
        try {
            var resultado = calculo.calcular();
            atual = resultado.painel();
            incidentesAbertos = resultado.incidentesAbertos();
            if (emFalha) {
                emFalha = false;
                LOG.info("O painel de status voltou a ser calculado");
            }
        } catch (RuntimeException e) {
            if (!emFalha) {
                emFalha = true;
                LOG.error("Não foi possível calcular o painel de status; os dados passam a constar como "
                        + "desatualizados até o banco voltar", e);
            }
            Painel ultimo = atual;
            if (ultimo != null) {
                atual = ultimo.comoDesatualizado();
            }
        }
        Painel painel = painel();
        metricas.atualizar(painel, incidentesAbertos);
        transmissor.onNext(painel);
    }
}
