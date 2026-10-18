package dev.hwei.memory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface MemoryRepository extends JpaRepository<MemoryFact, UUID> {

    List<MemoryFact> findAllByOrderByUpdatedAtDesc(Pageable pageable);

    @Query("select m from MemoryFact m where lower(m.content) = lower(:content)")
    Optional<MemoryFact> findByContentIgnoreCase(@Param("content") String content);

    /**
     * Recherche plein texte en français (racinisation : « révisions » trouve « réviser »),
     * classée par pertinence. {@code query} est une expression tsquery déjà nettoyée.
     */
    @Query(value = """
            select * from memory_fact
            where search @@ to_tsquery('french', :query)
            order by ts_rank(search, to_tsquery('french', :query)) desc, updated_at desc
            limit :limit""", nativeQuery = true)
    List<MemoryFact> search(@Param("query") String query, @Param("limit") int limit);
}
