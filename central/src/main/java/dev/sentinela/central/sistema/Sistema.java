package dev.sentinela.central.sistema;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Sistema monitorado. O identificador é um UUID guardado como texto. */
@Entity
@Table(name = "sistema")
public class Sistema extends PanacheEntityBase {

    @Id
    @Column(name = "id", length = 36)
    public String id;

    @Column(name = "nome", nullable = false, length = 100)
    public String nome;

    @Column(name = "url", nullable = false, length = 2048)
    public String url;

    @Column(name = "falhas_seguidas", nullable = false)
    public int falhasSeguidas;

    @Column(name = "ultimo_resultado_em")
    public Instant ultimoResultadoEm;

    @Column(name = "ultimo_sucesso")
    public Boolean ultimoSucesso;

    @Column(name = "ultimo_tempo_ms")
    public Long ultimoTempoMs;
}
