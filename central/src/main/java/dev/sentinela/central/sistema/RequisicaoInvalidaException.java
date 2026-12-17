package dev.sentinela.central.sistema;

/** Dado recusado pelo cadastro; vira resposta 400 com a mensagem. */
public class RequisicaoInvalidaException extends RuntimeException {

    public RequisicaoInvalidaException(String mensagem) {
        super(mensagem);
    }
}
