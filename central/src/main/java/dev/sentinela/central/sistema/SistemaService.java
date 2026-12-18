package dev.sentinela.central.sistema;

import dev.sentinela.central.incidente.Incidentes;
import dev.sentinela.central.outbox.Outbox;
import dev.sentinela.contratos.AlvoEvento;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;

@ApplicationScoped
public class SistemaService {

    static final String MOTIVO_REMOCAO = "Sistema removido";
    static final String TOPICO_ALVOS = "alvos";
    static final String MENSAGEM_NOME_REPETIDO = "Já existe um sistema com esse nome";
    private static final String RESTRICAO_NOME = "uk_sistema_nome";
    private static final int TAMANHO_NOME = 100;
    private static final int TAMANHO_URL = 2048;

    @Inject
    Outbox outbox;

    @Inject
    Incidentes incidentes;

    @Inject
    Clock relogio;

    public List<Sistema> listar() {
        return Sistema.list("order by nome");
    }

    @Transactional
    public Sistema criar(String nome, String url) {
        var sistema = new Sistema();
        sistema.id = UUID.randomUUID().toString();
        sistema.nome = nomeValido(nome);
        sistema.url = urlValida(url);
        sistema.persist();
        gravarOuRecusarNomeRepetido();
        publicarAlvo(sistema);
        return sistema;
    }

    @Transactional
    public Sistema atualizar(String id, String nome, String url) {
        Sistema sistema = bloquear(id);
        sistema.nome = nomeValido(nome);
        sistema.url = urlValida(url);
        gravarOuRecusarNomeRepetido();
        publicarAlvo(sistema);
        return sistema;
    }

    @Transactional
    public void remover(String id) {
        Sistema sistema = bloquear(id);
        incidentes.encerrarSeAberto(sistema, relogio.instant(), MOTIVO_REMOCAO);
        sistema.delete();
        outbox.registrar(TOPICO_ALVOS, sistema.id, null);
    }

    /**
     * Bloqueia a linha do sistema até o fim da transação ({@link Sistema#bloquear}), antes de
     * {@link Outbox#registrar}: assim, para uma mesma chave, a ordem dos ids da outbox é a
     * ordem de commit.
     */
    private static Sistema bloquear(String id) {
        Sistema sistema = Sistema.bloquear(id);
        if (sistema == null) {
            throw new SistemaNaoEncontradoException(id);
        }
        return sistema;
    }

    private void publicarAlvo(Sistema sistema) {
        outbox.registrar(TOPICO_ALVOS, sistema.id, new AlvoEvento(sistema.id, sistema.nome, sistema.url));
    }

    /** A restrição única do banco decide, inclusive entre requisições simultâneas. */
    private static void gravarOuRecusarNomeRepetido() {
        try {
            Sistema.flush();
        } catch (PersistenceException e) {
            if (violaNomeUnico(e)) {
                throw new RequisicaoInvalidaException(MENSAGEM_NOME_REPETIDO);
            }
            throw e;
        }
    }

    private static boolean violaNomeUnico(Throwable erro) {
        for (Throwable t = erro; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException violacao
                    && violacao.getMessage() != null
                    && violacao.getMessage().contains(RESTRICAO_NOME)) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    static String nomeValido(String nome) {
        if (nome == null || nome.isBlank()) {
            throw new RequisicaoInvalidaException("O nome do sistema é obrigatório");
        }
        String limpo = nome.strip();
        if (limpo.length() > TAMANHO_NOME) {
            throw new RequisicaoInvalidaException(
                    "O nome do sistema deve ter no máximo " + TAMANHO_NOME + " caracteres");
        }
        return limpo;
    }

    /** Aceita só URL absoluta http ou https com host; hosts internos são permitidos de propósito. */
    static String urlValida(String url) {
        String mensagem = "A URL deve ser absoluta, com http ou https e um endereço, "
                + "e ter no máximo " + TAMANHO_URL + " caracteres";
        if (url == null || url.isBlank() || url.strip().length() > TAMANHO_URL) {
            throw new RequisicaoInvalidaException(mensagem);
        }
        String limpa = url.strip();
        try {
            URI uri = new URI(limpa);
            String esquema = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!(esquema.equals("http") || esquema.equals("https")) || uri.getHost() == null) {
                throw new RequisicaoInvalidaException(mensagem);
            }
        } catch (URISyntaxException e) {
            throw new RequisicaoInvalidaException(mensagem);
        }
        return limpa;
    }
}
