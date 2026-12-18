package dev.sentinela.alertas;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Evento que já gerou alerta; o id do evento é a chave e barra repetições. */
@Entity
@Table(name = "alerta_enviado")
public class AlertaEnviado extends PanacheEntityBase {

    @Id
    @Column(name = "evento_id", length = 36)
    public String eventoId;

    @Column(name = "enviado_em", nullable = false)
    public Instant enviadoEm;

    public AlertaEnviado() {
    }

    public AlertaEnviado(String eventoId, Instant enviadoEm) {
        this.eventoId = eventoId;
        this.enviadoEm = enviadoEm;
    }
}
