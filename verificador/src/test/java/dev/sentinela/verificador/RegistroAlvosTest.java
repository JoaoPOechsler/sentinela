package dev.sentinela.verificador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.sentinela.contratos.AlvoEvento;
import java.util.List;
import org.junit.jupiter.api.Test;

class RegistroAlvosTest {

    private final RegistroAlvos registro = new RegistroAlvos();

    @Test
    void valorNuloRemoveAlvo() {
        registro.aplicar("a", new AlvoEvento("a", "A", "http://a"));
        registro.aplicar("b", new AlvoEvento("b", "B", "http://b"));
        registro.aplicar("a", null);
        assertEquals(List.of("b"), registro.todos().stream().map(AlvoEvento::id).toList());
    }

    @Test
    void novoValorSubstituiOAnterior() {
        registro.aplicar("a", new AlvoEvento("a", "A", "http://a"));
        registro.aplicar("a", new AlvoEvento("a", "A2", "http://a2"));
        assertEquals(1, registro.todos().size());
        assertEquals("http://a2", registro.todos().iterator().next().url());
    }

    @Test
    void removerInexistenteNaoFalha() {
        registro.aplicar("x", null);
        assertTrue(registro.todos().isEmpty());
    }
}
