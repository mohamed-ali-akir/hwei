package dev.hwei.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ToolInputTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    @Test
    void unParametreObligatoireManquantDonneUneErreurClaire() {
        assertThatThrownBy(() -> new ToolInput(Map.of()).requireString("titre", 100))
                .isInstanceOf(ToolException.class).hasMessageContaining("« titre » est obligatoire");
    }

    @Test
    void unMauvaisTypeEstRefuse() {
        assertThatThrownBy(() -> new ToolInput(Map.of("n", "dix")).optionalInt("n", 1, 0, 10))
                .isInstanceOf(ToolException.class);
        assertThatThrownBy(() -> new ToolInput(Map.of("n", 2.5)).optionalInt("n", 1, 0, 10))
                .isInstanceOf(ToolException.class);
    }

    @Test
    void lesBornesSontVerifiees() {
        assertThat(new ToolInput(Map.of("n", 3)).optionalInt("n", 1, 0, 10)).isEqualTo(3);
        assertThatThrownBy(() -> new ToolInput(Map.of("n", 11)).optionalInt("n", 1, 0, 10))
                .isInstanceOf(ToolException.class);
    }

    @Test
    void lesDatesAvecOuSansFuseauSontAcceptees() {
        assertThat(new ToolInput(Map.of("d", "2026-10-21T18:00")).optionalDateTime("d", PARIS))
                .contains(LocalDateTime.of(2026, 10, 21, 18, 0));
        assertThat(new ToolInput(Map.of("d", "2026-10-21T16:00Z")).optionalDateTime("d", PARIS))
                .contains(LocalDateTime.of(2026, 10, 21, 18, 0));
        assertThatThrownBy(() -> new ToolInput(Map.of("d", "demain")).optionalDateTime("d", PARIS))
                .isInstanceOf(ToolException.class);
    }

    @Test
    void uneChaineVideEstConsidereeCommeAbsente() {
        assertThat(new ToolInput(Map.of("s", "   ")).optionalString("s", 10)).isEmpty();
    }

    @Test
    void uneListeEstValidee() {
        assertThat(new ToolInput(Map.of("l", List.of("a", "b"))).optionalStringList("l", 5, 10))
                .containsExactly("a", "b");
        assertThatThrownBy(() -> new ToolInput(Map.of("l", List.of(1))).optionalStringList("l", 5, 10))
                .isInstanceOf(ToolException.class);
    }

    @Test
    void uneDateHeureDonneSonJourPourUneDateSeule() {
        assertThat(new ToolInput(Map.of("d", "2026-10-21")).optionalDate("d")).contains(java.time.LocalDate.of(2026, 10, 21));
        assertThat(new ToolInput(Map.of("d", "2026-10-21T00:00")).optionalDate("d")).contains(java.time.LocalDate.of(2026, 10, 21));
        assertThat(new ToolInput(Map.of("d", "2026-10-21T00:00:00+02:00")).optionalDate("d"))
                .contains(java.time.LocalDate.of(2026, 10, 21));
        assertThatThrownBy(() -> new ToolInput(Map.of("d", "demain")).optionalDate("d"))
                .isInstanceOf(ToolException.class).hasMessageContaining("date ISO 8601");
    }
}
