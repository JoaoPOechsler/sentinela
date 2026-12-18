package dev.sentinela.alertas;

import jakarta.annotation.Priority;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Canal dos testes: guarda o que foi enviado e pode falhar de forma controlada. */
@Alternative
@Priority(1)
@Singleton
public class CanalDeTeste implements CanalAlerta {

    static final List<String> ENVIADAS = new CopyOnWriteArrayList<>();
    /** Falhas restantes por trecho de texto: enquanto a mensagem tiver o trecho e o contador for > 0, falha. */
    static final Map<String, Integer> FALHAS = new ConcurrentHashMap<>();
    /** Trechos de mensagens que falham até serem liberados, sugerindo nova tentativa em 1 s (a espera real segue o intervalo crescente). */
    static final Map<String, Boolean> SEGURAS = new ConcurrentHashMap<>();
    static volatile Consumer<String> aoEnviar = m -> { };

    @Override
    public void enviar(String mensagem) {
        for (var trecho : SEGURAS.keySet()) {
            if (mensagem.contains(trecho)) {
                throw new FalhaDeEnvioException("canal fora do ar (teste)", 1_000);
            }
        }
        for (var e : FALHAS.entrySet()) {
            if (mensagem.contains(e.getKey()) && FALHAS.merge(e.getKey(), -1, Integer::sum) >= 0) {
                throw new FalhaDeEnvioException("falha simulada");
            }
        }
        aoEnviar.accept(mensagem);
        ENVIADAS.add(mensagem);
    }

    static long contar(String trecho) {
        return ENVIADAS.stream().filter(m -> m.contains(trecho)).count();
    }
}
