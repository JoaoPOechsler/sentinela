package dev.sentinela.central.status;

import dev.sentinela.central.incidente.Incidente;
import dev.sentinela.central.resultado.Resultado;
import dev.sentinela.central.sistema.Sistema;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Calcula o painel de status. Um único cálculo a cada 2 s atende todas as conexões ao vivo, a
 * página e as métricas; as leituras devolvem o último resultado calculado.
 */
@ApplicationScoped
public class StatusService {

    private static final Logger LOG = Logger.getLogger(StatusService.class);
    static final Duration LIMITE_SEM_DADOS = Duration.ofSeconds(60);
    static final Duration JANELA_DISPONIBILIDADE = Duration.ofHours(24);
    static final int MAXIMO_INCIDENTES = 20;

    @Inject
    Clock relogio;

    @Inject
    MetricasStatus metricas;

    private final BroadcastProcessor<Painel> transmissor = BroadcastProcessor.create();
    private volatile Painel atual;

    /** Último painel calculado; calcula na hora se ainda não houver nenhum (primeira chamada). */
    public Painel painel() {
        Painel painel = atual;
        return painel != null ? painel : atualizar();
    }

    /** Fluxo ao vivo: entrega o painel atual ao assinar e depois cada novo cálculo. */
    public Multi<Painel> aoVivo() {
        return Multi.createBy().concatenating().streams(
                Multi.createFrom().deferred(() -> Multi.createFrom().item(painel())), transmissor);
    }

    @Scheduled(every = "2s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP, identity = "atualiza-painel")
    void atualizarPeriodicamente() {
        try {
            atualizar();
        } catch (RuntimeException e) {
            LOG.warn("Não foi possível calcular o painel de status", e);
        }
    }

    synchronized Painel atualizar() {
        Calculo calculo = calcularCompleto();
        Painel painel = calculo.painel();
        atual = painel;
        metricas.atualizar(painel, calculo.incidentesAbertos());
        transmissor.onNext(painel);
        return painel;
    }

    /** O painel e o total de incidentes abertos (que pode passar dos 20 listados). */
    record Calculo(Painel painel, int incidentesAbertos) {
    }

    public Painel calcular() {
        return calcularCompleto().painel();
    }

    @Transactional
    Calculo calcularCompleto() {
        Instant agora = relogio.instant();
        Map<String, Incidente> abertos = new HashMap<>();
        for (Incidente i : Incidente.<Incidente>list("encerradoEm is null")) {
            abertos.put(i.sistemaId, i);
        }
        Map<String, double[]> contagens = contarResultados(agora.minus(JANELA_DISPONIBILIDADE));

        List<StatusSistema> sistemas = Sistema.<Sistema>list("order by nome").stream()
                .map(s -> statusDe(s, agora, abertos.get(s.id), contagens.get(s.id)))
                .toList();
        List<ResumoIncidente> incidentes = Incidente.<Incidente>find("order by abertoEm desc, id desc")
                .page(0, MAXIMO_INCIDENTES).list().stream()
                .map(i -> new ResumoIncidente(UUID.fromString(i.codigo), i.sistemaNome, i.abertoEm, i.encerradoEm,
                        i.motivo))
                .toList();
        return new Calculo(new Painel(sistemas, incidentes), abertos.size());
    }

    private StatusSistema statusDe(Sistema s, Instant agora, Incidente aberto, double[] contagem) {
        boolean semDados = s.ultimoResultadoEm == null
                || Duration.between(s.ultimoResultadoEm, agora).compareTo(LIMITE_SEM_DADOS) > 0;
        Estado estado = semDados ? Estado.SEM_DADOS : aberto != null ? Estado.FORA : Estado.NO_AR;
        Long tempo = estado == Estado.NO_AR && Boolean.TRUE.equals(s.ultimoSucesso) ? s.ultimoTempoMs : null;
        Instant foraDesde = estado == Estado.FORA ? aberto.abertoEm : null;
        return new StatusSistema(s.id, s.nome, estado, tempo, disponibilidade(contagem), foraDesde);
    }

    /** Porcentagem com uma casa decimal; com falhas, nunca arredonda para 100. */
    static Double disponibilidade(double[] contagem) {
        if (contagem == null || contagem[0] == 0) {
            return null;
        }
        double total = contagem[0];
        double sucessos = contagem[1];
        double valor = Math.round(sucessos * 1000.0 / total) / 10.0;
        return sucessos < total && valor >= 100.0 ? 99.9 : valor;
    }

    /** Por sistema: {total, sucessos} desde o instante dado. */
    private Map<String, double[]> contarResultados(Instant desde) {
        List<Object[]> linhas = Resultado.getEntityManager().createQuery(
                "select r.sistemaId, count(r), sum(case when r.sucesso = true then 1 else 0 end) "
                        + "from Resultado r where r.verificadoEm >= :desde group by r.sistemaId", Object[].class)
                .setParameter("desde", desde).getResultList();
        Map<String, double[]> contagens = new HashMap<>();
        for (Object[] l : linhas) {
            contagens.put((String) l[0], new double[] {((Number) l[1]).doubleValue(), ((Number) l[2]).doubleValue()});
        }
        return contagens;
    }
}
