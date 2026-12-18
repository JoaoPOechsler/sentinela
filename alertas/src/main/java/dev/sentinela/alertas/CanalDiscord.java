package dev.sentinela.alertas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Envia o alerta a um webhook do Discord. O endereço contém o token do webhook: ele nunca vai para
 * log nem para mensagem de exceção, e por isso as exceções de rede não são encadeadas.
 */
public class CanalDiscord implements CanalAlerta {

    static final Duration TEMPO_CONEXAO = Duration.ofSeconds(5);
    static final Duration TEMPO_REQUISICAO = Duration.ofSeconds(10);
    static final long ESPERA_MAXIMA_429_MS = 60_000;
    /** O Discord recusa conteúdo acima de 2000 caracteres; recusa definitiva travaria a fila. */
    static final int LIMITE_CONTEUDO = 1900;

    private final URI webhook;
    private final ObjectMapper mapper;
    private final HttpClient cliente;

    CanalDiscord(URI webhook, ObjectMapper mapper) {
        this.webhook = webhook;
        this.mapper = mapper;
        this.cliente = HttpClient.newBuilder().connectTimeout(TEMPO_CONEXAO)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    /** Aceita só https. A mensagem de erro não repete o valor recebido. */
    static CanalDiscord criar(String endereco, ObjectMapper mapper) {
        URI uri;
        try {
            uri = URI.create(endereco.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("DISCORD_WEBHOOK_URL não é um endereço válido; use https://...");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new IllegalStateException("DISCORD_WEBHOOK_URL deve ser um endereço https://...");
        }
        return new CanalDiscord(uri, mapper);
    }

    @Override
    public void enviar(String mensagem) {
        HttpResponse<String> resposta;
        try {
            String corpo = mapper.writeValueAsString(Map.of(
                    "content", neutralizar(mensagem),
                    "allowed_mentions", Map.of("parse", java.util.List.of())));
            var requisicao = HttpRequest.newBuilder(webhook).timeout(TEMPO_REQUISICAO)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(corpo)).build();
            resposta = cliente.send(requisicao, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalhaDeEnvioException("Envio ao Discord interrompido");
        } catch (IOException e) {
            throw new FalhaDeEnvioException("Falha de rede ao enviar ao Discord (" + e.getClass().getSimpleName() + ")");
        }
        int status = resposta.statusCode();
        if (status >= 200 && status < 300) {
            return;
        }
        if (status == 429) {
            throw new FalhaDeEnvioException("Discord limitou o envio (HTTP 429)", esperaDe(resposta.body()));
        }
        throw new FalhaDeEnvioException("Discord recusou o envio (HTTP " + status + ")");
    }

    private long esperaDe(String corpo) {
        try {
            JsonNode no = mapper.readTree(corpo).path("retry_after");
            if (no.isNumber() && no.asDouble() >= 0) {
                return (long) Math.min(no.asDouble() * 1000, ESPERA_MAXIMA_429_MS);
            }
        } catch (IOException | RuntimeException e) {
            // corpo ilegível: vale a espera crescente de quem chama
        }
        return -1;
    }

    /**
     * O Discord interpreta markdown e menções. Nomes e motivos vêm de fora: escapa os caracteres de
     * markdown, quebra "@" com um espaço de largura zero e limita o tamanho. As menções também são
     * desligadas em {@code allowed_mentions}.
     */
    static String neutralizar(String texto) {
        var sb = new StringBuilder();
        for (char c : texto.replace('\n', ' ').replace('\r', ' ').toCharArray()) {
            if ("\\*_~`|>#[]()<".indexOf(c) >= 0) {
                sb.append('\\').append(c);
            } else if (c == '@') {
                sb.append(c).append('\u200B');
            } else {
                sb.append(c);
            }
        }
        if (sb.length() > LIMITE_CONTEUDO) {
            sb.setLength(LIMITE_CONTEUDO);
            if (Character.isHighSurrogate(sb.charAt(sb.length() - 1))) {
                sb.setLength(sb.length() - 1);
            }
            // não deixa uma barra solta no fim escapar o reticências
            while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\\') {
                sb.setLength(sb.length() - 1);
            }
            sb.append("…");
        }
        return sb.toString();
    }
}
