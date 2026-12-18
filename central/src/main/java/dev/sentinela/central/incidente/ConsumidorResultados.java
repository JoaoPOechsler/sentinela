package dev.sentinela.central.incidente;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sentinela.contratos.ResultadoEvento;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.hibernate.exception.ConstraintViolationException;
import org.jboss.logging.Logger;

/**
 * Consome o tópico {@code resultados}. O método bloqueante só retorna depois do commit, e é
 * então que a mensagem é confirmada. Mensagens são tratadas uma a uma, na ordem de chegada.
 * Mensagem inválida é registrada e descartada; erro de banco repete a mesma mensagem, com espera
 * crescente e limitada, até dar certo, sem nunca derrubar o canal.
 */
@ApplicationScoped
public class ConsumidorResultados {

    private static final Logger LOG = Logger.getLogger(ConsumidorResultados.class);
    static final long ESPERA_INICIAL_MS = 500;
    static final long ESPERA_MAXIMA_MS = 10_000;

    @Inject
    ObjectMapper mapper;

    @Inject
    ProcessadorResultado processador;

    private volatile boolean encerrando;

    @Incoming("resultados")
    @Blocking
    public void consumir(String conteudo) {
        ResultadoEvento resultado = ler(conteudo);
        if (resultado == null) {
            return;
        }
        long espera = ESPERA_INICIAL_MS;
        while (true) {
            try {
                processador.processar(resultado);
                return;
            } catch (RuntimeException e) {
                if (violacaoDeRestricao(e)) {
                    LOG.warnf("Resultado %s violou uma restrição do banco e foi ignorado: %s",
                            resultado.eventoId(), e.toString());
                    return;
                }
                if (!erroDeBanco(e)) {
                    LOG.errorf(e, "Resultado %s não pôde ser processado e foi descartado", resultado.eventoId());
                    return;
                }
                LOG.warnf("Erro de banco ao processar o resultado %s; nova tentativa em %d ms: %s",
                        resultado.eventoId(), espera, e.toString());
                dormir(espera);
                espera = Math.min(espera * 2, ESPERA_MAXIMA_MS);
            }
        }
    }

    private ResultadoEvento ler(String conteudo) {
        try {
            ResultadoEvento r = mapper.readValue(conteudo, ResultadoEvento.class);
            if (r == null || r.eventoId() == null || r.sistemaId() == null || r.verificadoEm() == null) {
                LOG.warnf("Resultado sem campos obrigatórios ignorado: %s", conteudo);
                return null;
            }
            return r;
        } catch (Exception e) {
            LOG.warnf("Mensagem inválida em resultados ignorada (%s): %s", e.getClass().getSimpleName(), conteudo);
            return null;
        }
    }

    private void dormir(long ms) {
        if (encerrando) {
            throw new IllegalStateException("Aplicação encerrando; a mensagem será lida de novo na próxima partida");
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrompido durante a espera para repetir a mensagem", e);
        }
    }

    static boolean violacaoDeRestricao(Throwable erro) {
        for (Throwable t = erro; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ConstraintViolationException || t instanceof SQLIntegrityConstraintViolationException) {
                return true;
            }
        }
        return false;
    }

    static boolean erroDeBanco(Throwable erro) {
        for (Throwable t = erro; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof SQLException) {
                return true;
            }
        }
        return false;
    }

    @PreDestroy
    void encerrar() {
        encerrando = true;
    }
}
