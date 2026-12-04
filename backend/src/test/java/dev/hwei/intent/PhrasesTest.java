package dev.hwei.intent;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PhrasesTest {

    @Test
    void leNettoyageRetireLeMotDActivationEtLaPonctuation() {
        assertThat(Phrases.clean("Hey Hwei, rappelle-moi de dormir.")).isEqualTo("rappelle-moi de dormir");
        assertThat(Phrases.clean("hwei : mes tâches !")).isEqualTo("mes tâches");
        assertThat(Phrases.normalize("  Ça  VA’ ")).isEqualTo("ca va'");
    }

    @Test
    void leMotDActivationAvecUnTiretEstRetire() {
        assertThat(Phrases.clean("Hé-Hwei, mes tâches")).isEqualTo("mes tâches");
        assertThat(Phrases.clean("hey - hwei : rappelle-moi de dormir")).isEqualTo("rappelle-moi de dormir");
        // Un mot qui commence seulement comme le mot d'activation reste intact.
        assertThat(Phrases.clean("Hello, mes tâches")).isEqualTo("Hello, mes tâches");
    }

    @Test
    void lesDemandesComposeesSontDetectees() {
        assertThat(Phrases.isCompound("rappelle-moi de X dans 10 minutes et envoie un mail à Paul")).isTrue();
        assertThat(Phrases.isCompound("rappelle-moi de faire les courses et la vaisselle dans 1 h")).isFalse();
    }
}
