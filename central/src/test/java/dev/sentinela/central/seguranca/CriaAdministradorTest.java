package dev.sentinela.central.seguranca;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.elytron.security.common.BcryptUtil;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

@QuarkusTest
class CriaAdministradorTest {

    private static final String SENHA_DE_TESTE = "senha-de-teste";

    private static void iniciaCom(Optional<String> senha) {
        var criador = new CriaAdministrador();
        criador.senha = senha;
        QuarkusTransaction.requiringNew().run(() -> criador.aoIniciar(null));
    }

    private static Usuario admin() {
        return QuarkusTransaction.requiringNew().call(() -> Usuario.findById("admin"));
    }

    @Test
    void semSenhaImpedeAInicializacao() {
        for (Optional<String> senha : List.of(Optional.<String>empty(), Optional.of(""), Optional.of("  "))) {
            var erro = assertThrows(IllegalStateException.class, () -> iniciaCom(senha));
            assertTrue(erro.getMessage().contains("SENTINELA_ADMIN_SENHA"), erro.getMessage());
        }
        // a falha não pode ter alterado o administrador
        assertTrue(BcryptUtil.matches(SENHA_DE_TESTE, admin().senhaHash));
    }

    @Test
    void guardaHashBcryptEAtualizaAoTrocarASenha() {
        Usuario inicial = admin();
        assertEquals("admin", inicial.papel);
        assertNotEquals(SENHA_DE_TESTE, inicial.senhaHash, "a senha não pode ficar em texto");
        assertTrue(inicial.senhaHash.startsWith("$2"), inicial.senhaHash);
        assertTrue(BcryptUtil.matches(SENHA_DE_TESTE, inicial.senhaHash));
        assertFalse(BcryptUtil.matches("outra-senha", inicial.senhaHash));

        try {
            iniciaCom(Optional.of("outra-senha"));

            Usuario trocado = admin();
            assertTrue(BcryptUtil.matches("outra-senha", trocado.senhaHash));
            assertFalse(BcryptUtil.matches(SENHA_DE_TESTE, trocado.senhaHash));
        } finally {
            iniciaCom(Optional.of(SENHA_DE_TESTE));
        }
        assertTrue(BcryptUtil.matches(SENHA_DE_TESTE, admin().senhaHash));
    }
}
