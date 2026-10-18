package dev.hwei.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ConversationTest {

    @Test
    void leTitreReprendLePremierMessageSurUneLigne() {
        assertThat(Conversation.titleFrom("  Prépare\nmon   environnement  ")).isEqualTo("Prépare mon environnement");
    }

    @Test
    void unTitreTropLongEstTronqueProprement() {
        String title = Conversation.titleFrom("a".repeat(100));

        assertThat(title).hasSize(60).endsWith("…");
    }

    @Test
    void unMessageVideDonneUnTitreParDefaut() {
        assertThat(Conversation.titleFrom("   ")).isEqualTo("Nouvelle conversation");
        assertThat(Conversation.titleFrom(null)).isEqualTo("Nouvelle conversation");
    }
}
