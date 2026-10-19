package dev.hwei.pc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * Ce que l'appli PC sait faire, tel qu'elle l'a déclaré à son démarrage (projets, profils de travail).
 * Gardé en mémoire seulement : la source de vérité reste la liste blanche locale de l'appli PC.
 */
@Component
public class PcCatalog {

    public record Project(String name, String description) {
    }

    public record Profile(String name, String description) {
    }

    public record Snapshot(List<Project> projects, List<Profile> profiles, Instant updatedAt) {

        static final Snapshot EMPTY = new Snapshot(List.of(), List.of(), null);

        public Optional<Project> project(String name) {
            return projects.stream().filter(p -> p.name().equalsIgnoreCase(name)).findFirst();
        }

        public Optional<Profile> profile(String name) {
            return profiles.stream().filter(p -> p.name().equalsIgnoreCase(name)).findFirst();
        }
    }

    private final AtomicReference<Snapshot> current = new AtomicReference<>(Snapshot.EMPTY);

    public Snapshot current() {
        return current.get();
    }

    void replace(List<Project> projects, List<Profile> profiles, Instant now) {
        current.set(new Snapshot(List.copyOf(projects), List.copyOf(profiles), now));
    }
}
