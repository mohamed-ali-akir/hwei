package dev.hwei;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;

/**
 * Lance Hwei en local <b>sans Docker</b>, avec un PostgreSQL embarqué dont les données sont conservées
 * dans {@code ~/.hwei/postgres} (ou {@code HWEI_LOCAL_DB_DIR}).
 *
 * <pre>./mvnw spring-boot:test-run</pre>
 *
 * Pour un usage durable, un PostgreSQL classique (docker compose ou installation Windows) reste conseillé.
 */
public final class LocalHweiApplication {

    private LocalHweiApplication() {
    }

    public static void main(String[] args) throws IOException {
        Path dataDir = Path.of(System.getenv().getOrDefault("HWEI_LOCAL_DB_DIR",
                System.getProperty("user.home") + "/.hwei/postgres"));
        Files.createDirectories(dataDir);
        EmbeddedPostgres postgres = EmbeddedPostgres.builder()
                .setDataDirectory(dataDir)
                .setCleanDataDirectory(false)
                .setPort(Integer.parseInt(System.getenv().getOrDefault("HWEI_LOCAL_DB_PORT", "54329")))
                .start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                postgres.close();
            } catch (IOException ignored) {
                // arrêt de la JVM
            }
        }));
        System.setProperty("spring.datasource.url", postgres.getJdbcUrl("postgres", "postgres"));
        System.setProperty("spring.datasource.username", "postgres");
        System.setProperty("spring.datasource.password", "postgres");
        SpringApplication.run(HweiApplication.class, args);
    }
}
