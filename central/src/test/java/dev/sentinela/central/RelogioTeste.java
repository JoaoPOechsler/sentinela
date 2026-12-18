package dev.sentinela.central;

import jakarta.annotation.Priority;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Singleton;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Relógio dos testes: o do sistema, até que um teste fixe o instante. Chame {@link #liberar()} ao fim. */
@Alternative
@Priority(1)
@Singleton
public class RelogioTeste extends Clock {

    private volatile Instant fixo;

    public void fixar(Instant instante) {
        this.fixo = instante;
    }

    public void liberar() {
        this.fixo = null;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        Instant f = fixo;
        return f != null ? f : Instant.now();
    }
}
