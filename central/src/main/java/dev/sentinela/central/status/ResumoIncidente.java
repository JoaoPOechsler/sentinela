package dev.sentinela.central.status;

import java.time.Instant;
import java.util.UUID;

/** Incidente para a página de status; {@code encerradoEm} nulo significa "em andamento". */
public record ResumoIncidente(UUID id, String sistemaNome, Instant abertoEm, Instant encerradoEm, String motivo) {
}
