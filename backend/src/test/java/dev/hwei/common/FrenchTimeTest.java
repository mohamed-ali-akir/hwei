package dev.hwei.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FrenchTimeTest {

    /** Lundi 19 octobre 2026, 14 h 30. */
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 10, 19, 14, 30, 0, 0, ZoneId.of("Europe/Paris"));

    @ParameterizedTest(name = "« {0} » → {1}")
    @CsvSource(delimiter = '|', value = {
            // délais
            "dans 10 minutes|2026-10-19T14:40",
            "dans une demi-heure|2026-10-19T15:00",
            "dans 1h30|2026-10-19T16:00",
            "dans deux heures|2026-10-19T16:30",
            "dans 3 jours|2026-10-22T14:30",
            // heures sans jour : prochaine occurrence
            "à 18h|2026-10-19T18:00",
            "vers 20 h|2026-10-19T20:00",
            "à 9h30|2026-10-20T09:30",
            "midi|2026-10-20T12:00",
            // jours relatifs et moments
            "demain|2026-10-20T09:00",
            "demain matin|2026-10-20T09:00",
            "demain matin vers 9h30|2026-10-20T09:30",
            "demain à 14 h|2026-10-20T14:00",
            "après-demain soir|2026-10-21T19:00",
            "ce soir|2026-10-19T19:00",
            "ce soir vers 8h|2026-10-19T20:00",
            "en fin d'après-midi|2026-10-19T17:00",
            "en fin d'après-midi, genre vers 17h|2026-10-19T17:00",
            "dans la soirée|2026-10-19T19:00",
            "dans la matinée|2026-10-20T10:00",
            "demain dans la matinée|2026-10-20T10:00",
            "cet après-midi à 4 h|2026-10-19T16:00",
            // jours de la semaine et dates
            "vendredi|2026-10-23T09:00",
            "vendredi à 15h|2026-10-23T15:00",
            "lundi|2026-10-26T09:00",
            "mardi prochain|2026-10-27T09:00",
            "le 25|2026-10-25T09:00",
            "le 25 octobre à 14h|2026-10-25T14:00",
            "le 3|2026-11-03T09:00",
            "le 2 janvier|2027-01-02T09:00",
            "2026-12-24|2026-12-24T09:00",
            // forme ISO demandée par les consignes communes des agents
            "2026-10-21T18:00|2026-10-21T18:00",
            "2026-10-21T18:00:00|2026-10-21T18:00",
            "2026-10-21 18:00|2026-10-21T18:00",
    })
    void lesMomentsCourantsSontCompris(String text, String expected) {
        assertThat(FrenchTime.parse(text, NOW)).hasValueSatisfying(at ->
                assertThat(at.toLocalDateTime().toString()).isEqualTo(expected));
    }

    @ParameterizedTest(name = "« {0} » refusé")
    @ValueSource(strings = {
            "plus tard", "un de ces jours", "bientôt", "ce matin à 7h", "à 25h", "le 31 février",
            "dans un moment", "demain ou après-demain", "vendredi ou samedi", "",
    })
    void lesMomentsFlousOuImpossiblesSontRefuses(String text) {
        assertThat(FrenchTime.parse(text, NOW)).isEmpty();
    }

    @ParameterizedTest(name = "« {0} » dit le {1} → {2}")
    @CsvSource(delimiter = '|', value = {
            // Fin de mois : le prochain mois qui a ce jour, jamais un autre jour (avant : 28 février).
            "le 30|2027-01-31|2027-03-30",
            "le 29|2027-01-31|2027-03-29",
            "le 31|2026-04-15|2026-05-31",
            "le 30|2027-02-10|2027-03-30",
            "le 5|2026-12-20|2027-01-05",
    })
    void unJourSansMoisVaAuProchainMoisQuiLeContient(String text, String today, String expected) {
        ZonedDateTime now = java.time.LocalDate.parse(today).atTime(8, 0).atZone(ZoneId.of("Europe/Paris"));
        assertThat(FrenchTime.parse(text, now)).hasValueSatisfying(at ->
                assertThat(at.toLocalDate().toString()).isEqualTo(expected));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"10 minutes|10", "une heure et demie|90", "un quart d'heure|15"})
    void lesDelaisSeulsSontCompris(String text, long minutes) {
        assertThat(FrenchTime.delay(text)).contains(Duration.ofMinutes(minutes));
    }
}
