package dev.sentinela.central.seguranca;

import io.quarkus.elytron.security.common.BcryptUtil;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.transaction.Transactional;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/** Cria o administrador e atualiza o hash da senha a cada partida. Sem senha, a aplicação não inicia. */
@ApplicationScoped
public class CriaAdministrador {

    private static final Logger LOG = Logger.getLogger(CriaAdministrador.class);
    static final String NOME = "admin";

    /** Vem de SENTINELA_ADMIN_SENHA; em testes e no modo dev, de propriedades do perfil. */
    @ConfigProperty(name = "sentinela.admin.senha")
    Optional<String> senha;

    /** Devolve a senha ou falha com uma mensagem clara, sem repetir o valor recebido. */
    public static String exigirSenha(Optional<String> senha) {
        String valor = senha.orElse("");
        if (valor.isBlank()) {
            throw new IllegalStateException(
                    "A variável SENTINELA_ADMIN_SENHA precisa estar definida e não pode ser vazia");
        }
        return valor;
    }

    @Transactional
    void aoIniciar(@Observes StartupEvent evento) {
        String valor = exigirSenha(senha);
        Usuario admin = Usuario.findById(NOME);
        if (admin == null) {
            admin = new Usuario();
            admin.nome = NOME;
        }
        admin.senhaHash = BcryptUtil.bcryptHash(valor);
        admin.papel = "admin";
        admin.persist();
        LOG.info("Administrador configurado");
    }
}
