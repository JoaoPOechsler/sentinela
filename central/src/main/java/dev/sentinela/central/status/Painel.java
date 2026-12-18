package dev.sentinela.central.status;

import java.time.Instant;
import java.util.List;

/**
 * Tudo o que a página de status mostra: sistemas e até 20 incidentes, os mais recentes primeiro.
 * {@code calculadoEm} diz quando os dados foram lidos do banco (nulo se nunca foram);
 * {@code desatualizado} avisa que o cálculo falhou ou está velho, e então nenhum sistema aparece
 * como "no ar".
 */
public record Painel(List<StatusSistema> sistemas, List<ResumoIncidente> incidentes, Instant calculadoEm,
        boolean desatualizado) {

    /** Mesma lista, mas sem afirmar nada sobre o estado atual: todo sistema vira "sem dados". */
    public Painel comoDesatualizado() {
        var semDados = sistemas.stream()
                .map(s -> new StatusSistema(s.id(), s.nome(), Estado.SEM_DADOS, null, null, null))
                .toList();
        return new Painel(semDados, incidentes, calculadoEm, true);
    }
}
