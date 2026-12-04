package dev.hwei.memory;

import dev.hwei.ai.MemoryContext;
import dev.hwei.common.ConflictException;
import dev.hwei.common.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Mémoire longue de Hwei. L'utilisateur peut tout consulter, corriger et supprimer
 * (page « Ce que Hwei sait de moi »).
 */
@Service
public class MemoryService implements MemoryContext {

    static final int MAX_FACTS = 2000;
    static final int CONTEXT_FACTS = 5;
    static final int MAX_QUERY_WORDS = 12;

    private final MemoryRepository repository;
    private final Clock clock;

    MemoryService(MemoryRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public record MemoryView(UUID id, String content, MemoryCategory category, Instant createdAt, Instant updatedAt) {

        static MemoryView of(MemoryFact f) {
            return new MemoryView(f.getId(), f.getContent(), f.getCategory(), f.getCreatedAt(), f.getUpdatedAt());
        }
    }

    /** Enregistre un fait ; s'il existe déjà (à la casse près), il est simplement rafraîchi. */
    @Transactional
    public MemoryView remember(String content, MemoryCategory category) {
        Instant now = clock.instant();
        var existing = repository.findByContentIgnoreCase(content == null ? "" : content.strip().replaceAll("\\s+", " "));
        if (existing.isPresent()) {
            existing.get().update(existing.get().getContent(), category, now);
            return MemoryView.of(existing.get());
        }
        if (repository.count() >= MAX_FACTS) {
            throw new IllegalStateException("La mémoire est pleine (" + MAX_FACTS + " souvenirs). Fais du tri dans les réglages.");
        }
        return MemoryView.of(repository.save(new MemoryFact(content, category, now)));
    }

    @Transactional
    public MemoryView update(UUID id, String content, MemoryCategory category) {
        MemoryFact fact = repository.findById(id).orElseThrow(() -> new NotFoundException("Souvenir introuvable"));
        // Même texte qu'un autre souvenir (à la casse près) : l'index unique ferait échouer l'écriture en 500.
        var same = repository.findByContentIgnoreCase(content == null ? "" : content.strip().replaceAll("\\s+", " "));
        if (same.isPresent() && !same.get().getId().equals(id)) {
            throw new ConflictException("Hwei connaît déjà ce souvenir : modifie ou supprime l'autre.");
        }
        fact.update(content, category, clock.instant());
        return MemoryView.of(fact);
    }

    @Transactional(readOnly = true)
    public MemoryView get(UUID id) {
        return MemoryView.of(repository.findById(id).orElseThrow(() -> new NotFoundException("Souvenir introuvable")));
    }

    @Transactional
    public void forget(UUID id) {
        repository.delete(repository.findById(id).orElseThrow(() -> new NotFoundException("Souvenir introuvable")));
    }

    @Transactional(readOnly = true)
    public List<MemoryView> list(int limit) {
        return repository.findAllByOrderByUpdatedAtDesc(PageRequest.of(0, Math.clamp(limit, 1, MAX_FACTS)))
                .stream().map(MemoryView::of).toList();
    }

    @Transactional(readOnly = true)
    public List<MemoryView> search(String text, int limit) {
        String query = toTsQuery(text);
        if (query.isEmpty()) {
            return List.of();
        }
        return repository.search(query, Math.clamp(limit, 1, 50)).stream().map(MemoryView::of).toList();
    }

    @Override
    public String relevantMemories(String message) {
        return search(message, CONTEXT_FACTS).stream()
                .map(m -> "- " + m.content())
                .collect(Collectors.joining("\n"));
    }

    /**
     * Transforme un texte libre en requête « mot1 | mot2 | … » : n'importe quel mot significatif suffit,
     * le classement fait remonter les souvenirs qui en contiennent le plus.
     * Seuls des lettres et chiffres sont conservés : aucun opérateur tsquery ne peut être injecté.
     */
    static String toTsQuery(String text) {
        if (text == null) {
            return "";
        }
        return Arrays.stream(text.toLowerCase(Locale.FRENCH).split("[^\\p{L}\\p{N}]+"))
                .filter(word -> word.length() >= 3)
                .distinct()
                .limit(MAX_QUERY_WORDS)
                .collect(Collectors.joining(" | "));
    }
}
