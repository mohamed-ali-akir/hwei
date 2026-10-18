package dev.hwei.ai;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hwei.ai.Turn.Role;
import java.util.List;
import org.junit.jupiter.api.Test;

class TranscriptTest {

    @Test
    void lHistoriqueNormalAlterneLesRoles() {
        List<Turn> turns = Transcript.normalize(List.of(
                new Turn(Role.USER, "a"), new Turn(Role.ASSISTANT, "b")), "c");

        assertThat(turns).containsExactly(
                new Turn(Role.USER, "a"), new Turn(Role.ASSISTANT, "b"), new Turn(Role.USER, "c"));
    }

    @Test
    void deuxMessagesDuMemeRoleSontFusionnes() {
        List<Turn> turns = Transcript.normalize(List.of(
                new Turn(Role.USER, "a"), new Turn(Role.ASSISTANT, "b"), new Turn(Role.ASSISTANT, "✅ fait")), "c");

        assertThat(turns).hasSize(3);
        assertThat(turns.get(1).text()).isEqualTo("b\n\n✅ fait");
    }

    @Test
    void unMessageUtilisateurSansReponseEstFusionneAvecLeNouveau() {
        List<Turn> turns = Transcript.normalize(List.of(new Turn(Role.USER, "resté sans réponse")), "nouveau");

        assertThat(turns).containsExactly(new Turn(Role.USER, "resté sans réponse\n\nnouveau"));
    }

    @Test
    void lHistoriqueCommenceToujoursParLUtilisateurEtIgnoreLesMessagesVides() {
        List<Turn> turns = Transcript.normalize(List.of(
                new Turn(Role.ASSISTANT, "orphelin"), new Turn(Role.USER, " "), new Turn(Role.USER, "a")), "b");

        assertThat(turns).containsExactly(new Turn(Role.USER, "a\n\nb"));
    }
}
