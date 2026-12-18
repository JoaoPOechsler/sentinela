package dev.sentinela.central.resultado;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Resultado de uma verificação já processado; o id do evento é a chave e barra repetições. */
@Entity
@Table(name = "resultado")
public class Resultado extends PanacheEntityBase {

    @Id
    @Column(name = "evento_id", length = 36)
    public String eventoId;

    @Column(name = "sistema_id", nullable = false, length = 36)
    public String sistemaId;

    @Column(name = "verificado_em", nullable = false)
    public Instant verificadoEm;

    @Column(name = "sucesso", nullable = false)
    public boolean sucesso;

    @Column(name = "status_http")
    public Integer statusHttp;

    @Column(name = "tempo_ms", nullable = false)
    public long tempoMs;
}
