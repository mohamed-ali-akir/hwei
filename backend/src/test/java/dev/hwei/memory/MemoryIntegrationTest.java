package dev.hwei.memory;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

@IntegrationTest
class MemoryIntegrationTest {

    @Autowired
    MemoryService memory;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Environment environment;

    @BeforeEach
    void clean() {
        jdbc.update("delete from memory_fact");
    }

    @Test
    void laRechercheEnFrancaisTolereLesVariantesDeMots() {
        memory.remember("Son tuteur de stage s'appelle M. Durand", MemoryCategory.PERSONNE);
        memory.remember("Il préfère réviser le soir", MemoryCategory.PREFERENCE);

        assertThat(memory.relevantMemories("Prépare un mail pour mon tuteur")).contains("M. Durand");
        assertThat(memory.relevantMemories("Planifie mes révisions")).contains("réviser le soir");
        assertThat(memory.relevantMemories("Quel temps fait-il ?")).isEmpty();
    }

    @Test
    void lesSouvenirsLesPlusPertinentsSortentEnPremier() {
        memory.remember("Le projet Hwei utilise Spring Boot", MemoryCategory.PROJET);
        memory.remember("Le projet StagePilot utilise Laravel et Livewire avec Laravel Sail", MemoryCategory.PROJET);

        var results = memory.search("projet laravel livewire", 5);

        assertThat(results.getFirst().content()).contains("StagePilot");
    }

    @Test
    void unDoublonNEstPasEnregistreDeuxFois() {
        memory.remember("Il est en BTS SIO", MemoryCategory.ETUDES);
        memory.remember("il est en  BTS SIO ", MemoryCategory.ETUDES);

        assertThat(memory.list(10)).hasSize(1);
    }

    @Test
    void lesOperateursDeRechercheSontNeutralises() {
        memory.remember("Il aime le café", MemoryCategory.PREFERENCE);

        assertThat(MemoryService.toTsQuery("café & !(drop) | :*")).isEqualTo("café | drop");
        assertThat(memory.search("':* & |", 5)).isEmpty();
    }

    @Test
    void lUtilisateurPeutConsulterCorrigerEtSupprimer() {
        var api = new TestApi(environment);
        var saved = memory.remember("Il habite à Mâcon", MemoryCategory.AUTRE);

        assertThat(api.json(api.get("/api/v1/memories")).findValuesAsString("content")).containsExactly("Il habite à Mâcon");

        var response = api.put("/api/v1/memories/" + saved.id(),
                java.util.Map.of("content", "Il habite à Chalon-sur-Saône", "category", "AUTRE"));
        assertThat(response.status()).isEqualTo(200);
        assertThat(memory.relevantMemories("Chalon")).contains("Chalon-sur-Saône");

        assertThat(api.delete("/api/v1/memories/" + saved.id()).status()).isEqualTo(204);
        assertThat(memory.list(10)).isEmpty();
    }
}
