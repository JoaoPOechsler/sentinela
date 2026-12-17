package dev.sentinela.central.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Instant;

@ApplicationScoped
public class Outbox {

    @Inject
    ObjectMapper mapper;

    /**
     * Grava o evento na transação em curso; o publicador o envia depois do commit.
     * Evento nulo vira mensagem de valor nulo. Sem transação ativa, falha.
     * <p>
     * Regra de ordem por chave: o id da outbox é atribuído no insert, não no commit. Quem
     * registra evento de uma entidade deve, antes de chamar este método, bloquear a linha dessa
     * entidade (PESSIMISTIC_WRITE) e mantê-lo até o commit. Assim duas transações sobre a mesma
     * chave se serializam e a ordem dos ids segue a ordem de commit.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void registrar(String topico, String chave, Object eventoOuNulo) {
        var pendente = new EventoPendente();
        pendente.topico = topico;
        pendente.chave = chave;
        pendente.conteudo = serializar(eventoOuNulo);
        pendente.criadoEm = Instant.now();
        pendente.persist();
    }

    private String serializar(Object evento) {
        if (evento == null) {
            return null;
        }
        try {
            return mapper.writeValueAsString(evento);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Evento não serializável: " + evento.getClass().getName(), e);
        }
    }
}
