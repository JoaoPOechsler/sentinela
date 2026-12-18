package dev.sentinela.alertas;

import dev.sentinela.contratos.IncidenteEvento;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.function.LongConsumer;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.hibernate.exception.ConstraintViolationException;
import org.jboss.logging.Logger;

/**
 * Envia o alerta de um evento e o registra. Ordem: ignora se o evento já foi registrado; envia,
 * repetindo com espera crescente até conseguir (sem desistir); registra. Uma queda entre o envio e
 * o registro pode repetir um alerta: é a limitação da entrega "pelo menos uma vez" sem coordenação
 * com o destino.
 */
@ApplicationScoped
public class ProcessadorAlerta {

    private static final Logger LOG = Logger.getLogger(ProcessadorAlerta.class);
    static final long ESPERA_INICIAL_MS = 1_000;
    static final long ESPERA_MAXIMA_MS = 60_000;
    private static final String CHAVE_ALERTA = "alerta_enviado.PRIMARY";

    @Inject
    CanalAlerta canal;

    @Inject
    Clock relogio;

    @ConfigProperty(name = "alertas.fuso")
    String fuso;

    /** Espera entre tentativas; injetável para os testes. */
    LongConsumer esperar = this::dormir;

    /** Consulta de existência do registro; injetável para os testes. */
    java.util.function.Predicate<String> existencia = this::existe;

    private Mensagens mensagens;
    private volatile boolean encerrando;

    /** Valida o fuso já na partida, em vez de na primeira mensagem. */
    void iniciar(@Observes StartupEvent evento) {
        mensagens();
    }

    private Mensagens mensagens() {
        if (mensagens == null) {
            try {
                mensagens = new Mensagens(ZoneId.of(fuso));
            } catch (DateTimeException e) {
                throw new IllegalStateException("alertas.fuso inválido: '" + fuso + "'. Exemplo: America/Sao_Paulo");
            }
        }
        return mensagens;
    }

    public void processar(IncidenteEvento evento) {
        String id = evento.eventoId().toString();
        if (Boolean.TRUE.equals(comRepeticaoNoBanco(id, "consultar", () -> existencia.test(id)))) {
            LOG.infof("Evento %s já tinha gerado alerta; ignorado", id);
            return;
        }
        String mensagem = mensagens().montar(evento);
        enviar(id, mensagem);
        comRepeticaoNoBanco(id, "registrar", () -> {
            registrar(id);
            return null;
        });
    }

    private void enviar(String id, String mensagem) {
        long espera = ESPERA_INICIAL_MS;
        while (true) {
            try {
                canal.enviar(mensagem);
                return;
            } catch (RuntimeException e) {
                long sugerida = e instanceof FalhaDeEnvioException f ? f.esperaSugeridaMs() : -1;
                // a espera sugerida nunca fica abaixo do passo atual (evita laço sem pausa com retry_after 0)
                long aguardar = sugerida >= 0 ? Math.max(espera, Math.min(sugerida, ESPERA_MAXIMA_MS)) : espera;
                // só a mensagem: o canal garante que ela não traz o endereço do webhook
                LOG.warnf("Falha ao enviar o alerta do evento %s; nova tentativa em %d ms: %s: %s",
                        id, aguardar, e.getClass().getSimpleName(), e.getMessage());
                esperar.accept(aguardar);
                espera = Math.min(espera * 2, ESPERA_MAXIMA_MS);
            }
        }
    }

    /**
     * Executa a operação de banco repetindo em erro transitório. Duplicidade do registro conta como
     * sucesso; erro definitivo é registrado no log e a mensagem segue (repetir só reenviaria o alerta).
     */
    private <T> T comRepeticaoNoBanco(String id, String acao, java.util.function.Supplier<T> operacao) {
        long espera = ESPERA_INICIAL_MS;
        while (true) {
            try {
                return operacao.get();
            } catch (RuntimeException e) {
                switch (classificar(e)) {
                    case DUPLICADO -> {
                        LOG.infof("Evento %s já estava registrado por outra tentativa", id);
                        return null;
                    }
                    case DEFINITIVO -> {
                        LOG.errorf(e, "Não foi possível %s o evento %s; seguindo sem o registro", acao, id);
                        return null;
                    }
                    case REPETIR -> {
                        LOG.warnf("Erro de banco ao %s o evento %s; nova tentativa em %d ms: %s", acao, id, espera, e);
                        esperar.accept(espera);
                        espera = Math.min(espera * 2, ESPERA_MAXIMA_MS);
                    }
                }
            }
        }
    }

    private boolean existe(String id) {
        return QuarkusTransaction.requiringNew().call(() -> AlertaEnviado.findById(id) != null);
    }

    private void registrar(String id) {
        QuarkusTransaction.requiringNew().run(() -> new AlertaEnviado(id, relogio.instant()).persistAndFlush());
    }

    enum Tratamento { DUPLICADO, DEFINITIVO, REPETIR }

    /**
     * Só a duplicidade da chave de {@code alerta_enviado} é sucesso. Outra violação de integridade ou
     * erro de dado (SQLState 22 e 23) nunca passará. Falha transitória ou desconhecida é repetida.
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
            return violacao ? Tratamento.DEFINITIVO : Tratamento.REPETIR;
        }
        String estado = sql.getSQLState() == null ? "" : sql.getSQLState();
        if (sql.getErrorCode() == 1062 && sql.getMessage() != null && sql.getMessage().contains(CHAVE_ALERTA)) {
            return Tratamento.DUPLICADO;
        }
        if (violacao || sql instanceof SQLIntegrityConstraintViolationException
                || estado.startsWith("22") || estado.startsWith("23")) {
            return Tratamento.DEFINITIVO;
        }
        return Tratamento.REPETIR;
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
