package dev.hwei.usage;

import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface LlmUsageRepository extends JpaRepository<LlmUsage, Long> {

    @Query("select coalesce(sum(u.costUsd), 0) from LlmUsage u where u.createdAt >= :since")
    BigDecimal totalCostSince(@Param("since") Instant since);

    @Query("select count(u) from LlmUsage u where u.createdAt >= :since")
    long countSince(@Param("since") Instant since);
}
