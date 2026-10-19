package dev.hwei.intent;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PhrasesTest {

    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 10, 19, 14, 30, 0, 0, ZoneId.of("Europe/Paris"));

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "10 minutes|10", "10 min|10", "1 minute|1", "une minute|1", "cinq minutes|5", "quinze minutes|15",
            "une heure|60", "1 h|60", "2 heures|120", "1h30|90", "1 h 30|90", "une heure et demie|90",
            "une demi-heure|30", "un quart d'heure|15", "trois quarts d'heure|45", "45 min.|45",
    })
    void lesDelaisCourantsSontCompris(String text, long minutes) {
        assertThat(Phrases.delay(text)).contains(Duration.ofMinutes(minutes));
    }

    @ParameterizedTest
    @ValueSource(strings = {"un moment", "longtemps", "10 minutes 30", "0 minute", "10000 heures", "la semaine prochaine"})
    void lesDelaisFlousOuAbsurdesSontRefuses(String text) {
        assertThat(Phrases.delay(text)).isEmpty();
    }

    @Test
    void uneHeureSansJourEstAujourdhuiSiElleNEstPasPassee() {
        assertThat(Phrases.clockTime("à 18h", NOW)).contains(NOW.withHour(18).withMinute(0));
        assertThat(Phrases.clockTime("a 9 h 15", NOW)).contains(NOW.plusDays(1).withHour(9).withMinute(15));
    }

    @Test
    void lesJoursEtMomentsSontPrisEnCompte() {
        assertThat(Phrases.clockTime("demain à 9h30", NOW)).contains(NOW.plusDays(1).withHour(9).withMinute(30));
        assertThat(Phrases.clockTime("ce soir vers 8 h", NOW)).contains(NOW.withHour(20).withMinute(0));
        assertThat(Phrases.clockTime("ce matin à 7 h", NOW)).isEmpty(); // déjà passé : on ne devine pas
        assertThat(Phrases.clockTime("à 25 h", NOW)).isEmpty();
    }

    @Test
    void leNettoyageRetireLeMotDActivationEtLaPonctuation() {
        assertThat(Phrases.clean("Hey Hwei, rappelle-moi de dormir.")).isEqualTo("rappelle-moi de dormir");
        assertThat(Phrases.clean("hwei : mes tâches !")).isEqualTo("mes tâches");
        assertThat(Phrases.normalize("  Ça  VA’ ")).isEqualTo("ca va'");
    }

    @Test
    void lesDemandesComposeesSontDetectees() {
        assertThat(Phrases.isCompound("rappelle-moi de X dans 10 minutes et envoie un mail à Paul")).isTrue();
        assertThat(Phrases.isCompound("rappelle-moi de faire les courses et la vaisselle dans 1 h")).isFalse();
    }
}
