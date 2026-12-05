package dev.hwei.demo;

import dev.hwei.config.HweiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Verrous vérifiés au démarrage du mode démo : s'ils ne tiennent pas, l'application refuse de démarrer.
 * <ul>
 *   <li>aucune IA payante : seul Ollama (local, gratuit) est accepté, sans clé Claude ;</li>
 *   <li>la base doit s'appeler {@value #DATABASE} : la remise à zéro de la démo vide les tables,
 *       elle ne doit jamais tomber sur la vraie base de l'utilisateur.</li>
 * </ul>
 */
@Component
@Profile("demo")
class DemoGuard {

    static final String DATABASE = "hwei_demo";
    private static final Logger log = LoggerFactory.getLogger(DemoGuard.class);

    DemoGuard(HweiProperties properties, JdbcTemplate jdbc) {
        verify(properties.ai(), jdbc.queryForObject("select current_database()", String.class));
        log.warn("MODE DÉMO : agenda et mails fictifs, aucun compte Google, aucun envoi réel, données remises à zéro.");
    }

    static void verify(HweiProperties.Ai ai, String database) {
        if (!ai.usesOllama()) {
            throw new IllegalStateException("Mode démo : seule l'IA locale est permise (HWEI_AI_PROVIDER=ollama).");
        }
        if (ai.apiKey() != null && !ai.apiKey().isBlank()) {
            throw new IllegalStateException("Mode démo : aucune clé d'API Claude ne doit être fournie (vide ANTHROPIC_API_KEY).");
        }
        if (!DATABASE.equals(database)) {
            throw new IllegalStateException("Mode démo : la base doit s'appeler « " + DATABASE + " » (elle est remise à zéro). "
                    + "Base actuelle : « " + database + " ». Lance la démo avec docker-compose.demo.yml.");
        }
    }
}
