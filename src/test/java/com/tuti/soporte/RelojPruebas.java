package com.tuti.soporte;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
public class RelojPruebas {
    @Bean
    @Primary
    Clock relojPrueba() {
        return Clock.fixed(Instant.parse("2026-11-07T15:00:00Z"),
                ZoneId.of("America/Argentina/Buenos_Aires"));
    }
}
