package dev.sentinela.contratos;

import java.time.Instant;
import java.util.UUID;

/** Resultado de uma verificação HTTP de um sistema. */
public record ResultadoEvento(
        UUID eventoId,
        String sistemaId,
        Instant verificadoEm,
        boolean sucesso,
        Integer statusHttp,
        long tempoMs,
        String erro) {
}
