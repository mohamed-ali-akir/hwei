package dev.hwei.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Un vrai PostgreSQL démarré une seule fois pour toute la suite de tests (pas besoin de Docker).
 * Il est arrêté automatiquement à la fin de la JVM.
 */
public final class EmbeddedDatabase {

    private static volatile EmbeddedPostgres instance;

    private EmbeddedDatabase() {
    }

    public static synchronized EmbeddedPostgres get() {
        if (instance == null) {
            try {
                instance = EmbeddedPostgres.builder().start();
                EmbeddedPostgres started = instance;
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    try {
                        started.close();
                    } catch (IOException ignored) {
                        // la JVM s'arrête de toute façon
                    }
                }));
            } catch (IOException e) {
                throw new UncheckedIOException("Impossible de démarrer PostgreSQL embarqué", e);
            }
        }
        return instance;
    }

    public static String jdbcUrl() {
        return get().getJdbcUrl("postgres", "postgres");
    }
}
