package dev.sentinela.central.status;

import java.time.Instant;

/**
 * Situação pública de um sistema; nunca inclui a URL. {@code tempoMs} só existe quando a última
 * verificação teve sucesso; {@code disponibilidade24h} é uma porcentagem, nula sem resultados.
 */
public record StatusSistema(String id, String nome, Estado estado, Long tempoMs, Double disponibilidade24h,
        Instant foraDesde) {
}
