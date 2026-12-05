package dev.hwei.demo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SimulatedAgentRunnerTest {

    @Test
    void leContexteAjouteParLeChefEstIgnore() {
        // Les souvenirs du contexte parlent d'agenda : seul le message de l'utilisateur compte.
        String input = "<contexte>\nMaintenant : lundi\nSouvenirs pertinents :\n- mon agenda est chargé\n</contexte>\n\nMes mails ?";

        assertThat(SimulatedAgentRunner.userMessage(input)).isEqualTo("\n\nMes mails ?");
        assertThat(SimulatedAgentRunner.userMessage("Salut")).isEqualTo("Salut");
    }

    @Test
    void lesAccentsEtLesMajusculesNeComptentPas() {
        assertThat(SimulatedAgentRunner.normalize("Qu'est-ce que j'ai AUJOURD'HUI ? Réunion, tâche"))
                .isEqualTo("qu'est-ce que j'ai aujourd'hui ? reunion, tache");
    }
}
