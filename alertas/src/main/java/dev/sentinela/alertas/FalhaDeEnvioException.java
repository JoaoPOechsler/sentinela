package dev.sentinela.alertas;

/**
 * Falha ao enviar um alerta. A mensagem nunca contém o endereço do canal. Se o destino pediu
 * uma espera (ex.: HTTP 429), ela vem em {@code esperaSugeridaMs}; senão, vale -1.
 */
public class FalhaDeEnvioException extends RuntimeException {

    private final long esperaSugeridaMs;

    public FalhaDeEnvioException(String mensagem) {
        this(mensagem, -1);
    }

    public FalhaDeEnvioException(String mensagem, long esperaSugeridaMs) {
        super(mensagem);
        this.esperaSugeridaMs = esperaSugeridaMs;
    }

    public long esperaSugeridaMs() {
        return esperaSugeridaMs;
    }
}
