package dev.hwei.task;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TaskRepository extends JpaRepository<Task, UUID> {

    /** Tâches ouvertes : celles avec échéance d'abord (les plus proches en premier), puis les autres. */
    @Query("select t from Task t where t.doneAt is null order by t.dueAt asc nulls last, t.createdAt asc")
    List<Task> findOpen(Pageable pageable);

    @Query("select t from Task t where t.doneAt is not null order by t.doneAt desc")
    List<Task> findDone(Pageable pageable);

    @Query("""
            select t from Task t
            where t.remindAt <= :now and t.remindedAt is null and t.doneAt is null
            order by t.remindAt asc""")
    List<Task> findDueReminders(@Param("now") Instant now, Pageable pageable);

    @Query("""
            select t from Task t
            where t.doneAt is null and t.dueAt is not null and t.dueAt < :until
            order by t.dueAt asc""")
    List<Task> findOpenDueBefore(@Param("until") Instant until, Pageable pageable);
}
