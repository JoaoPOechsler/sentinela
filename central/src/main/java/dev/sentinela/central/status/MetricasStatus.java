package dev.sentinela.central.status;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/**
 * Métricas do painel. As séries por sistema são criadas ao aparecer no painel e removidas quando
 * o sistema some. O estado existe sempre; tempo de resposta e disponibilidade só existem enquanto
 * há valor (sem NaN, que contaminaria médias). Os valores vêm do último painel, sem consultar o banco.
 */
@ApplicationScoped
public class MetricasStatus {

    static final String ESTADO = "sentinela_sistema_estado";
    static final String TEMPO = "sentinela_tempo_resposta_ms";
    static final String DISPONIBILIDADE = "sentinela_disponibilidade_24h";
    static final String INCIDENTES_ABERTOS = "sentinela_incidentes_abertos";

    /** Séries de um sistema: valor atual (lido pelos medidores) e as séries registradas, por nome. */
    private static final class Series {
        final AtomicReference<StatusSistema> valor;
        final Map<String, Meter.Id> registradas = new HashMap<>();

        Series(StatusSistema inicial) {
            this.valor = new AtomicReference<>(inicial);
        }
    }

    @Inject
    MeterRegistry registro;

    private final Map<String, Series> sistemas = new HashMap<>();
    private final AtomicInteger incidentesAbertos = new AtomicInteger();
    private boolean globaisRegistradas;

    synchronized void atualizar(Painel painel, int abertos) {
        if (!globaisRegistradas) {
            Gauge.builder(INCIDENTES_ABERTOS, incidentesAbertos, AtomicInteger::get)
                    .description("Incidentes abertos agora").register(registro);
            globaisRegistradas = true;
        }
        incidentesAbertos.set(abertos);

        Set<String> presentes = painel.sistemas().stream().map(StatusSistema::id).collect(Collectors.toSet());
        for (String id : new ArrayList<>(sistemas.keySet())) {
            if (!presentes.contains(id)) {
                removerTodas(sistemas.remove(id));
            }
        }
        for (StatusSistema s : painel.sistemas()) {
            Series series = sistemas.get(s.id());
            if (series != null && !series.valor.get().nome().equals(s.nome())) {
                // O nome é um rótulo: ao mudar, a série antiga sai e a nova entra com o nome atual.
                removerTodas(sistemas.remove(s.id()));
                series = null;
            }
            if (series == null) {
                series = new Series(s);
                sistemas.put(s.id(), series);
            }
            series.valor.set(s);
            Tags tags = Tags.of("sistema", s.nome());
            garantir(series, ESTADO, "1 no ar, 0 fora, -1 sem dados", tags, true,
                    r -> valorEstado(r.estado()));
            garantir(series, TEMPO, "Tempo da última resposta, em ms", tags, s.tempoMs() != null,
                    r -> r.tempoMs() == null ? Double.NaN : r.tempoMs());
            garantir(series, DISPONIBILIDADE, "Disponibilidade nas últimas 24 h, em %", tags,
                    s.disponibilidade24h() != null,
                    r -> r.disponibilidade24h() == null ? Double.NaN : r.disponibilidade24h());
        }
    }

    /** Registra a série se deve existir e ainda não existe; remove se não deve existir mais. */
    private void garantir(Series series, String nome, String descricao, Tags tags, boolean deveExistir,
            ToDoubleFunction<StatusSistema> leitura) {
        Meter.Id existente = series.registradas.get(nome);
        if (deveExistir && existente == null) {
            series.registradas.put(nome, Gauge.builder(nome, series.valor, r -> leitura.applyAsDouble(r.get()))
                    .description(descricao).tags(tags).register(registro).getId());
        } else if (!deveExistir && existente != null) {
            registro.remove(series.registradas.remove(nome));
        }
    }

    private void removerTodas(Series series) {
        series.registradas.values().forEach(registro::remove);
    }

    static double valorEstado(Estado estado) {
        return switch (estado) {
            case NO_AR -> 1;
            case FORA -> 0;
            case SEM_DADOS -> -1;
        };
    }
}
