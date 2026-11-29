package dev.hwei.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LogsTest {

    @Test
    void unCorpsCourtEstGardeSurUneLigne() {
        assertThat(Logs.body("{\"error\":\n\"quota\"}")).isEqualTo("{\"error\": \"quota\"}");
        assertThat(Logs.body(null)).isEmpty();
    }

    @Test
    void unCorpsLongEstTronque() {
        String body = "x".repeat(10_000);

        String logged = Logs.body(body);

        assertThat(logged).startsWith("x".repeat(Logs.MAX_BODY)).endsWith("… (10000 caractères)");
        assertThat(logged.length()).isLessThan(Logs.MAX_BODY + 30);
    }

    @Test
    void unRetourALaLigneNePeutPasFabriquerUneFausseLigneDeJournal() {
        assertThat(Logs.body("erreur\r\n2026-11-29 INFO faux message")).doesNotContain("\n").doesNotContain("\r");
    }
}
