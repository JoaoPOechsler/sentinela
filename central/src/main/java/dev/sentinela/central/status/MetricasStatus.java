package dev.sentinela.central.status;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Métricas do painel. As séries por sistema são criadas ao aparecer no painel e removidas quando
 * o sistema some; os valores vêm do último painel calculado, sem consultar o banco.
 */
@ApplicationScoped
public class MetricasStatus {

    static final String ESTADO = "sentinela_sistema_estado";
    static final String TEMPO = "sentinela_tempo_resposta_ms";
    static final String DISPONIBILIDADE = "sentinela_disponibilidade_24h";
    static final String INCIDENTES_ABERTOS = "sentinela_incidentes_abertos";

    @Inject
    MeterRegistry registro;

    private final Map<String, AtomicReference<StatusSistema>> sistemas = new HashMap<>();
    private final Map<String, List<Meter.Id>> series = new HashMap<>();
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
        for (String id : new ArrayList<>(series.keySet())) {
            if (!presentes.contains(id)) {
                series.remove(id).forEach(registro::remove);
                sistemas.remove(id);
            }
        }
        for (StatusSistema s : painel.sistemas()) {
            var referencia = sistemas.get(s.id());
            if (referencia == null) {
                referencia = new AtomicReference<>(s);
                sistemas.put(s.id(), referencia);
                series.put(s.id(), registrar(s.nome(), referencia));
            } else {
                // O nome pode mudar; a série antiga sai e a nova entra com o rótulo atual.
                if (!referencia.get().nome().equals(s.nome())) {
                    series.remove(s.id()).forEach(registro::remove);
                    referencia.set(s);
                    series.put(s.id(), registrar(s.nome(), referencia));
                } else {
                    referencia.set(s);
                }
            }
        }
    }

    private List<Meter.Id> registrar(String nome, AtomicReference<StatusSistema> referencia) {
        Tags tags = Tags.of("sistema", nome);
        List<Meter.Id> ids = new ArrayList<>();
        ids.add(Gauge.builder(ESTADO, referencia, r -> valorEstado(r.get().estado()))
                .description("1 no ar, 0 fora, -1 sem dados").tags(tags).register(registro).getId());
        ids.add(Gauge.builder(TEMPO, referencia, r -> r.get().tempoMs() == null ? Double.NaN : r.get().tempoMs())
                .description("Tempo da última resposta, em ms").tags(tags).register(registro).getId());
        ids.add(Gauge.builder(DISPONIBILIDADE, referencia,
                r -> r.get().disponibilidade24h() == null ? Double.NaN : r.get().disponibilidade24h())
                .description("Disponibilidade nas últimas 24 h, em %").tags(tags).register(registro).getId());
        return ids;
    }

    static double valorEstado(Estado estado) {
        return switch (estado) {
            case NO_AR -> 1;
            case FORA -> 0;
            case SEM_DADOS -> -1;
        };
    }
}
