package dev.sentinela.central.status;

import java.util.List;

/** Tudo o que a página de status mostra: sistemas e até 20 incidentes, os mais recentes primeiro. */
public record Painel(List<StatusSistema> sistemas, List<ResumoIncidente> incidentes) {
}
