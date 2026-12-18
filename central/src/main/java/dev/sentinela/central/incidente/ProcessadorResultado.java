package dev.sentinela.central.incidente;

import dev.sentinela.central.resultado.Resultado;
import dev.sentinela.central.sistema.Sistema;
import dev.sentinela.contratos.ResultadoEvento;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

/**
 * Grava um resultado, atualiza o estado do sistema e abre ou encerra incidente, tudo na mesma
 * transação e sob o bloqueio da linha do sistema (o mesmo de remover e atualizar).
 */
@ApplicationScoped
public class ProcessadorResultado {

    private static final Logger LOG = Logger.getLogger(ProcessadorResultado.class);
    static final int FALHAS_PARA_ABRIR = 3;

    @Inject
    Incidentes incidentes;

    @Transactional
    public void processar(ResultadoEvento r) {
        Sistema sistema = Sistema.bloquear(r.sistemaId());
        if (sistema == null) {
            LOG.debugf("Resultado de sistema inexistente ignorado: %s", r.sistemaId());
            return;
        }
        // com a linha bloqueada, a checagem é segura; a chave primária ainda decide o caso extremo
        if (Resultado.findById(r.eventoId().toString()) != null) {
            LOG.debugf("Resultado repetido ignorado: %s", r.eventoId());
            return;
        }
        gravar(r);

        // atrasado: fica no histórico, mas não mexe no estado nem nos incidentes
        if (sistema.ultimoResultadoEm != null && r.verificadoEm().isBefore(sistema.ultimoResultadoEm)) {
            return;
        }
        sistema.ultimoResultadoEm = r.verificadoEm();
        sistema.ultimoSucesso = r.sucesso();
        sistema.ultimoTempoMs = r.tempoMs();

        if (r.sucesso()) {
            sistema.falhasSeguidas = 0;
            incidentes.encerrarSeAberto(sistema, r.verificadoEm(), null);
            return;
        }
        sistema.falhasSeguidas++;
        if (sistema.falhasSeguidas >= FALHAS_PARA_ABRIR && !incidentes.temAberto(sistema.id)) {
            incidentes.abrir(sistema, r.verificadoEm(), motivo(r));
        }
    }

    private static void gravar(ResultadoEvento r) {
        var resultado = new Resultado();
        resultado.eventoId = r.eventoId().toString();
        resultado.sistemaId = r.sistemaId();
        resultado.verificadoEm = r.verificadoEm();
        resultado.sucesso = r.sucesso();
        resultado.statusHttp = r.statusHttp();
        resultado.tempoMs = r.tempoMs();
        resultado.persist();
    }

    static String motivo(ResultadoEvento r) {
        if (r.statusHttp() != null) {
            return "HTTP " + r.statusHttp();
        }
        return r.erro() == null || r.erro().isBlank() ? "Falha sem detalhe" : r.erro();
    }
}
