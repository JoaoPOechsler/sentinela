package dev.sentinela.alertas;

/** Destino de um alerta. Lança exceção se o envio falhar; quem chama repete até dar certo. */
public interface CanalAlerta {

    void enviar(String mensagem);
}
