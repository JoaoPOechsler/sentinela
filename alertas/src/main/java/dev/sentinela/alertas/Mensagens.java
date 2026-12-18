package dev.sentinela.alertas;

import dev.sentinela.contratos.IncidenteEvento;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Texto dos alertas. */
final class Mensagens {

    static final String MOTIVO_REMOCAO = "Sistema removido";
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final ZoneId fuso;

    Mensagens(ZoneId fuso) {
        this.fuso = fuso;
    }

    String montar(IncidenteEvento e) {
        return switch (e.tipo()) {
            case ABERTO -> "🔴 " + e.sistemaNome() + " está fora do ar desde "
                    + HORA.format(e.abertoEm().atZone(fuso)) + ". Motivo: " + (e.motivo() == null ? "não informado" : e.motivo());
            case ENCERRADO -> MOTIVO_REMOCAO.equals(e.motivo())
                    ? "⚪ " + e.sistemaNome() + " foi removido do monitoramento"
                    : "🟢 " + e.sistemaNome() + " voltou após " + duracao(Duration.between(e.abertoEm(), e.encerradoEm()));
        };
    }

    static String duracao(Duration d) {
        long minutos = d.toMinutes();
        if (minutos < 1) {
            return "menos de 1 min";
        }
        if (minutos < 60) {
            return minutos + " min";
        }
        long resto = minutos % 60;
        return minutos / 60 + " h" + (resto == 0 ? "" : " " + resto + " min");
    }
}
