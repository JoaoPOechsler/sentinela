package dev.sentinela.verificador;

import dev.sentinela.contratos.AlvoEvento;
import dev.sentinela.contratos.ResultadoEvento;
import jakarta.enterprise.context.ApplicationScoped;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Consulta um sistema por HTTP. Toda falha vira um resultado, nunca uma exceção. */
@ApplicationScoped
public class ClienteVerificacao {

    static final Duration LIMITE = Duration.ofSeconds(5);

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(LIMITE)
            .build();

    public ResultadoEvento verificar(AlvoEvento alvo) {
        long inicio = System.nanoTime();
        Instant verificadoEm = Instant.now();
        Integer status = null;
        String erro;
        boolean sucesso = false;
        CompletableFuture<HttpResponse<Void>> chamada = null;
        try {
            HttpRequest requisicao = HttpRequest.newBuilder(URI.create(alvo.url()))
                    .GET()
                    .timeout(LIMITE)
                    .build();
            chamada = http.sendAsync(requisicao, HttpResponse.BodyHandlers.discarding());
            // o limite vale para a verificação inteira, inclusive um corpo que trava
            status = chamada.get(LIMITE.toMillis(), TimeUnit.MILLISECONDS).statusCode();
            sucesso = status >= 200 && status < 400;
            erro = sucesso ? null : "HTTP " + status;
        } catch (TimeoutException e) {
            erro = "tempo limite de " + LIMITE.toSeconds() + " s excedido";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            erro = "verificação interrompida";
        } catch (ExecutionException e) {
            erro = descrever(e.getCause());
        } catch (RuntimeException e) {
            erro = descrever(e);
        } finally {
            if (chamada != null && !chamada.isDone()) {
                chamada.cancel(true);
            }
        }
        long tempoMs = (System.nanoTime() - inicio) / 1_000_000;
        return new ResultadoEvento(UUID.randomUUID(), alvo.id(), verificadoEm, sucesso, status, tempoMs, erro);
    }

    private static String descrever(Throwable causa) {
        if (causa == null) {
            return "falha desconhecida";
        }
        String mensagem = causa.getMessage();
        return mensagem == null || mensagem.isBlank()
                ? causa.getClass().getSimpleName()
                : causa.getClass().getSimpleName() + ": " + mensagem;
    }
}
