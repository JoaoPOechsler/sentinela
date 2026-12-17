package dev.sentinela.central;

import dev.sentinela.central.seguranca.CriaAdministrador;
import io.quarkus.runtime.Quarkus;
import io.quarkus.runtime.annotations.QuarkusMain;
import org.eclipse.microprofile.config.ConfigProvider;

/**
 * Confere a senha do administrador antes de qualquer outra coisa: sem isso, a falha de conexão
 * com o banco (migrações na partida) apareceria antes da mensagem sobre a senha.
 */
@QuarkusMain
public class Aplicacao {

    public static void main(String... args) {
        try {
            CriaAdministrador.exigirSenha(
                    ConfigProvider.getConfig().getOptionalValue("sentinela.admin.senha", String.class));
        } catch (IllegalStateException e) {
            System.err.println("ERRO: " + e.getMessage());
            System.exit(1);
        }
        Quarkus.run(args);
    }
}
