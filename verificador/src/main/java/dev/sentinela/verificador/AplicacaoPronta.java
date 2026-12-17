package dev.sentinela.verificador;

import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.ScheduledExecution;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

/** Impede verificações até a partida terminar e as mensagens estarem ligadas aos canais. */
@Singleton
public class AplicacaoPronta implements Scheduled.SkipPredicate {

    private volatile boolean pronta;

    void aoIniciar(@Observes @Priority(Integer.MAX_VALUE) StartupEvent evento) {
        pronta = true;
    }

    @Override
    public boolean test(ScheduledExecution execucao) {
        return !pronta;
    }
}
