package dev.sentinela.central.outbox;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Mensagem gravada na mesma transação do dado e publicada no Kafka depois. */
@Entity
@Table(name = "evento_pendente")
public class EventoPendente extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    public Long id;

    @Column(name = "topico", nullable = false, length = 100)
    public String topico;

    @Column(name = "chave", nullable = false, length = 100)
    public String chave;

    /** JSON já serializado; nulo vira mensagem de valor nulo. */
    @Column(name = "conteudo", columnDefinition = "MEDIUMTEXT")
    public String conteudo;

    @Column(name = "criado_em", nullable = false)
    public Instant criadoEm;

    @Column(name = "publicado_em")
    public Instant publicadoEm;
}
