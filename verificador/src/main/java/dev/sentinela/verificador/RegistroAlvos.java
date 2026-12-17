package dev.sentinela.verificador;

import dev.sentinela.contratos.AlvoEvento;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Sistemas monitorados no momento, mantidos a partir do tópico {@code alvos}. */
@ApplicationScoped
public class RegistroAlvos {

    private final Map<String, AlvoEvento> alvos = new ConcurrentHashMap<>();

    /** Valor nulo remove o sistema; qualquer outro valor o cadastra ou substitui. */
    public void aplicar(String id, AlvoEvento alvoOuNulo) {
        if (alvoOuNulo == null) {
            alvos.remove(id);
        } else {
            alvos.put(id, alvoOuNulo);
        }
    }

    public Collection<AlvoEvento> todos() {
        return List.copyOf(alvos.values());
    }
}
