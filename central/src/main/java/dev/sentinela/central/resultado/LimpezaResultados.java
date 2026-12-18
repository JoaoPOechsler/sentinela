package dev.sentinela.central.resultado;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.jboss.logging.Logger;

/** Apaga resultados com mais de 7 dias, em lotes pequenos para não segurar bloqueios por muito tempo. */
@ApplicationScoped
public class LimpezaResultados {

    private static final Logger LOG = Logger.getLogger(LimpezaResultados.class);
    static final Duration RETENCAO = Duration.ofDays(7);
    static final int TAMANHO_LOTE = 1000;

    @Inject
    Clock relogio;

    @Scheduled(every = "{sentinela.limpeza.intervalo}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP, identity = "limpeza-resultados")
    void executar() {
        long apagados = apagarAntigos();
        if (apagados > 0) {
            LOG.infof("Resultados com mais de 7 dias apagados: %d", apagados);
        }
    }

    /** Apaga, um lote por transação, tudo que for anterior ao limite de retenção. Devolve o total. */
    public long apagarAntigos() {
        Instant limite = relogio.instant().minus(RETENCAO);
        long total = 0;
        int apagados;
        do {
            apagados = QuarkusTransaction.requiringNew().call(() -> Resultado.getEntityManager()
                    .createNativeQuery("delete from resultado where verificado_em < ?1 limit " + TAMANHO_LOTE)
                    .setParameter(1, limite)
                    .executeUpdate());
            total += apagados;
        } while (apagados == TAMANHO_LOTE);
        return total;
    }
}
