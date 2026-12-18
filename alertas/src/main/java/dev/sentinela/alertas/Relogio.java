package dev.sentinela.alertas;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.time.Clock;

/** Relógio injetável, para que os testes controlem o "agora". */
public class Relogio {

    @Produces
    @Singleton
    Clock relogio() {
        return Clock.systemUTC();
    }
}
