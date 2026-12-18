package dev.sentinela.alertas;

import org.jboss.logging.Logger;

/** Canal usado quando não há webhook configurado: escreve o alerta no log. */
public class CanalLog implements CanalAlerta {

    /** Prefixo fixo, procurado pelo roteiro de verificação de ponta a ponta. */
    static final String PREFIXO = "ALERTA:";

    private static final Logger LOG = Logger.getLogger(CanalLog.class);

    @Override
    public void enviar(String mensagem) {
        LOG.infof("%s %s", PREFIXO, mensagem);
    }
}
