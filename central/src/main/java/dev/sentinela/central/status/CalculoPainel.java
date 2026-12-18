package dev.sentinela.central.status;

import dev.sentinela.central.incidente.Incidente;
import dev.sentinela.central.resultado.Resultado;
import dev.sentinela.central.sistema.Sistema;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Lê o banco e monta o painel. Separado de {@link StatusService} para que os testes simulem falhas. */
@ApplicationScoped
public class CalculoPainel {

    static final Duration LIMITE_SEM_DADOS = Duration.ofSeconds(60);
    static final Duration JANELA_DISPONIBILIDADE = Duration.ofHours(24);
    static final int MAXIMO_INCIDENTES = 20;

    /** O painel e o total de incidentes abertos (que pode passar dos 20 listados). */
    public record Calculo(Painel painel, int incidentesAbertos) {
    }

    @Inject
    Clock relogio;

    @Transactional
    public Calculo calcular() {
        Instant agora = relogio.instant();
        Map<String, Incidente> abertos = new HashMap<>();
        for (Incidente i : Incidente.<Incidente>list("encerradoEm is null")) {
            abertos.put(i.sistemaId, i);
        }
        Map<String, double[]> contagens = contarResultados(agora.minus(JANELA_DISPONIBILIDADE));

        List<StatusSistema> sistemas = Sistema.<Sistema>list("order by nome").stream()
                .map(s -> statusDe(s, agora, abertos.get(s.id), contagens.get(s.id)))
                .toList();
        List<ResumoIncidente> incidentes = Incidente.<Incidente>find("order by abertoEm desc, id desc")
                .page(0, MAXIMO_INCIDENTES).list().stream()
                .map(i -> new ResumoIncidente(UUID.fromString(i.codigo), i.sistemaNome, i.abertoEm, i.encerradoEm,
                        i.motivo))
                .toList();
        return new Calculo(new Painel(sistemas, incidentes, agora, false), abertos.size());
    }

    private StatusSistema statusDe(Sistema s, Instant agora, Incidente aberto, double[] contagem) {
        boolean semDados = s.ultimoResultadoEm == null
                || Duration.between(s.ultimoResultadoEm, agora).compareTo(LIMITE_SEM_DADOS) > 0;
        Estado estado = semDados ? Estado.SEM_DADOS : aberto != null ? Estado.FORA : Estado.NO_AR;
        Long tempo = estado == Estado.NO_AR && Boolean.TRUE.equals(s.ultimoSucesso) ? s.ultimoTempoMs : null;
        Instant foraDesde = estado == Estado.FORA ? aberto.abertoEm : null;
        return new StatusSistema(s.id, s.nome, estado, tempo, disponibilidade(contagem), foraDesde);
    }

    /** Porcentagem com uma casa decimal; com falhas, nunca arredonda para 100. */
    static Double disponibilidade(double[] contagem) {
        if (contagem == null || contagem[0] == 0) {
            return null;
        }
        double total = contagem[0];
        double sucessos = contagem[1];
        double valor = Math.round(sucessos * 1000.0 / total) / 10.0;
        return sucessos < total && valor >= 100.0 ? 99.9 : valor;
    }

    /** Por sistema: {total, sucessos} desde o instante dado. */
    private Map<String, double[]> contarResultados(Instant desde) {
        List<Object[]> linhas = Resultado.getEntityManager().createQuery(
                "select r.sistemaId, count(r), sum(case when r.sucesso = true then 1 else 0 end) "
                        + "from Resultado r where r.verificadoEm >= :desde group by r.sistemaId", Object[].class)
                .setParameter("desde", desde).getResultList();
        Map<String, double[]> contagens = new HashMap<>();
        for (Object[] l : linhas) {
            contagens.put((String) l[0], new double[] {((Number) l[1]).doubleValue(), ((Number) l[2]).doubleValue()});
        }
        return contagens;
    }
}
