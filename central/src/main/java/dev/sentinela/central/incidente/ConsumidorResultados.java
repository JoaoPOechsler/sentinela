package dev.sentinela.central.incidente;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sentinela.contratos.ResultadoEvento;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.function.LongConsumer;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.hibernate.exception.ConstraintViolationException;
import org.jboss.logging.Logger;

/**
 * Consome o tópico {@code resultados}. O método bloqueante só retorna depois do commit, e é
 * então que a mensagem é confirmada. Mensagens são tratadas uma a uma, na ordem de chegada.
 * Mensagem inválida é registrada e descartada; erro transitório do banco repete a mesma mensagem, com espera
 * crescente e limitada, até dar certo. A mensagem fica sem confirmação durante a queda do banco,
 * por isso o limite de idade de mensagem sem confirmação do conector está desligado (veja
 * application.properties); sem isso o canal falharia após 60 s.
 */
@ApplicationScoped
public class ConsumidorResultados {

    private static final Logger LOG = Logger.getLogger(ConsumidorResultados.class);
    static final long ESPERA_INICIAL_MS = 500;
    static final long ESPERA_MAXIMA_MS = 10_000;
    private static final String CHAVE_RESULTADO = "resultado.PRIMARY";

    @Inject
    ObjectMapper mapper;

    @Inject
    ProcessadorResultado processador;

    /** Espera entre tentativas; injetável para os testes. */
    LongConsumer esperar = this::dormir;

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
                switch (classificar(e)) {
                    case DUPLICADO -> {
                        LOG.infof("Resultado %s do sistema %s já estava gravado; ignorado",
                                resultado.eventoId(), resultado.sistemaId());
                        return;
                    }
                    case DESCARTAR -> {
                        LOG.errorf(e, "Resultado %s do sistema %s descartado: o banco o recusou de forma definitiva",
                                resultado.eventoId(), resultado.sistemaId());
                        return;
                    }
                    case REPETIR -> {
                        LOG.warnf("Erro de banco ao processar o resultado %s do sistema %s; nova tentativa em %d ms: %s",
                                resultado.eventoId(), resultado.sistemaId(), espera, e);
                        esperar.accept(espera);
                        espera = Math.min(espera * 2, ESPERA_MAXIMA_MS);
                    }
                    case FORA_DO_BANCO -> {
                        LOG.errorf(e, "Resultado %s do sistema %s descartado: falha que não é do banco",
                                resultado.eventoId(), resultado.sistemaId());
                        return;
                    }
                }
            }
        }
    }

    enum Tratamento { DUPLICADO, DESCARTAR, REPETIR, FORA_DO_BANCO }

    /**
     * Só a duplicidade da chave de {@code resultado} é sucesso. Outra violação de integridade ou
     * erro de dado (SQLState 22 e 23) nunca passará e é descartado. Falha transitória ou
     * desconhecida do banco é repetida. O que não vem do banco é descartado.
     */
    static Tratamento classificar(Throwable erro) {
        SQLException sql = null;
        boolean violacao = false;
        for (Throwable t = erro; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ConstraintViolationException) {
                violacao = true;
            }
            if (sql == null && t instanceof SQLException e) {
                sql = e;
            }
        }
        if (sql == null) {
            return violacao ? Tratamento.DESCARTAR : Tratamento.FORA_DO_BANCO;
        }
        String estado = sql.getSQLState() == null ? "" : sql.getSQLState();
        if (sql.getErrorCode() == 1062 && sql.getMessage() != null && sql.getMessage().contains(CHAVE_RESULTADO)) {
            return Tratamento.DUPLICADO;
        }
        if (violacao || sql instanceof SQLIntegrityConstraintViolationException
                || estado.startsWith("22") || estado.startsWith("23")) {
            return Tratamento.DESCARTAR;
        }
        return Tratamento.REPETIR;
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

    @PreDestroy
    void encerrar() {
        encerrando = true;
    }
}
