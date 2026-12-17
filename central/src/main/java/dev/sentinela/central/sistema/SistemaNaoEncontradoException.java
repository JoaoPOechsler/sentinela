package dev.sentinela.central.sistema;

/** Sistema inexistente; vira resposta 404. */
public class SistemaNaoEncontradoException extends RuntimeException {

    public SistemaNaoEncontradoException(String id) {
        super("Sistema não encontrado: " + id);
    }
}
