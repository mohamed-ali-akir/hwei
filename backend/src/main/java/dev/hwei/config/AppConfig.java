package dev.hwei.config;

import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(HweiProperties.class)
public class AppConfig {

    /**
     * Horloge injectée partout où l'heure compte, pour pouvoir la figer dans les tests.
     * Précision à la microseconde, comme PostgreSQL : une date renvoyée est identique à la date stockée.
     */
    @Bean
    Clock clock() {
        return Clock.tick(Clock.systemDefaultZone(), Duration.ofNanos(1_000));
    }
}
