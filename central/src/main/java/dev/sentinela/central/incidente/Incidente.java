package dev.sentinela.central.incidente;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Período em que um sistema ficou fora do ar. Aberto enquanto {@code encerradoEm} for nulo. */
@Entity
@Table(name = "incidente")
public class Incidente extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    /** Identificador público, usado nos eventos. */
    @Column(name = "codigo", nullable = false, length = 36, updatable = false)
    public String codigo;

    @Column(name = "sistema_id", nullable = false, length = 36)
    public String sistemaId;

    @Column(name = "sistema_nome", nullable = false, length = 100)
    public String sistemaNome;

    @Column(name = "aberto_em", nullable = false)
    public Instant abertoEm;

    @Column(name = "encerrado_em")
    public Instant encerradoEm;

    @Column(name = "motivo", length = 500)
    public String motivo;
}
