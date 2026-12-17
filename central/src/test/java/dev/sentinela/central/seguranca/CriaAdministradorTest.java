package dev.sentinela.central.seguranca;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class CriaAdministradorTest {

    private static CriaAdministrador comSenha(Optional<String> senha) {
        var criador = new CriaAdministrador();
        criador.senha = senha;
        return criador;
    }

    @Test
    void semSenhaImpedeAInicializacao() {
        for (Optional<String> senha : java.util.List.of(Optional.<String>empty(), Optional.of(""), Optional.of("  "))) {
            var erro = assertThrows(IllegalStateException.class, () -> comSenha(senha).aoIniciar(null));
            assertTrue(erro.getMessage().contains("SENTINELA_ADMIN_SENHA"), erro.getMessage());
            assertFalse(erro.getMessage().contains("  "), "a mensagem não deve repetir valores");
        }
    }
}
