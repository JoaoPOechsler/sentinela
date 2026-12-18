package dev.sentinela.central.incidente;

import dev.sentinela.central.outbox.Outbox;
import dev.sentinela.central.sistema.Sistema;
import dev.sentinela.contratos.IncidenteEvento;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.UUID;

/**
 * Abre e encerra incidentes e registra o evento na outbox. Exige transação em curso e o sistema
 * já bloqueado (veja {@link Sistema#bloquear}), como pede a regra de ordem da {@link Outbox}.
 */
@ApplicationScoped
public class Incidentes {

    static final String TOPICO = "incidentes";
    static final int TAMANHO_MOTIVO = 500;

    @Inject
    Outbox outbox;

    @Transactional(Transactional.TxType.MANDATORY)
    public void abrir(Sistema sistema, Instant quando, String motivo) {
        var incidente = new Incidente();
        incidente.codigo = UUID.randomUUID().toString();
        incidente.sistemaId = sistema.id;
        incidente.sistemaNome = sistema.nome;
        incidente.abertoEm = quando;
        incidente.motivo = truncar(motivo);
        incidente.persist();
        registrar(incidente, IncidenteEvento.Tipo.ABERTO);
    }

    /** Encerra o incidente aberto do sistema, se houver. Com {@code motivo} nulo, mantém o original. */
    @Transactional(Transactional.TxType.MANDATORY)
    public void encerrarSeAberto(Sistema sistema, Instant quando, String motivo) {
        Incidente incidente = abertoDe(sistema.id);
        if (incidente == null) {
            return;
        }
        incidente.encerradoEm = quando;
        if (motivo != null) {
            incidente.motivo = truncar(motivo);
        }
        registrar(incidente, IncidenteEvento.Tipo.ENCERRADO);
    }

    public boolean temAberto(String sistemaId) {
        return abertoDe(sistemaId) != null;
    }

    private static Incidente abertoDe(String sistemaId) {
        return Incidente.find("sistemaId = ?1 and encerradoEm is null", sistemaId).firstResult();
    }

    private void registrar(Incidente i, IncidenteEvento.Tipo tipo) {
        outbox.registrar(TOPICO, i.sistemaId, new IncidenteEvento(UUID.randomUUID(), UUID.fromString(i.codigo),
                i.sistemaId, i.sistemaNome, tipo, i.abertoEm, i.encerradoEm, i.motivo));
    }

    static String truncar(String texto) {
        if (texto == null) {
            return null;
        }
        return texto.length() <= TAMANHO_MOTIVO ? texto : texto.substring(0, TAMANHO_MOTIVO);
    }
}
