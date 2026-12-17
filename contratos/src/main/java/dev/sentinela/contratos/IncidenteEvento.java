package dev.sentinela.contratos;

import java.time.Instant;
import java.util.UUID;

/** Abertura ou encerramento de um incidente. */
public record IncidenteEvento(
        UUID eventoId,
        UUID incidenteId,
        String sistemaId,
        String sistemaNome,
        Tipo tipo,
        Instant abertoEm,
        Instant encerradoEm,
        String motivo) {

    public enum Tipo { ABERTO, ENCERRADO }
}
