package dev.hwei.task;

import dev.hwei.common.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskService {

    static final int MAX_LIST = 200;

    private final TaskRepository repository;
    private final Clock clock;

    TaskService(TaskRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public enum Filter { OPEN, DONE }

    public record TaskView(UUID id, String title, String notes, Instant dueAt, Instant remindAt, Instant doneAt,
                           Instant createdAt, Instant updatedAt) {

        static TaskView of(Task t) {
            return new TaskView(t.getId(), t.getTitle(), t.getNotes(), t.getDueAt(), t.getRemindAt(), t.getDoneAt(),
                    t.getCreatedAt(), t.getUpdatedAt());
        }
    }

    public record TaskDraft(String title, String notes, Instant dueAt, Instant remindAt) {
    }

    @Transactional
    public TaskView create(TaskDraft draft) {
        Instant now = clock.instant();
        return TaskView.of(repository.save(new Task(draft.title(), draft.notes(), draft.dueAt(), draft.remindAt(), now)));
    }

    @Transactional
    public TaskView update(UUID id, TaskDraft draft) {
        Task task = require(id);
        task.update(draft.title(), draft.notes(), draft.dueAt(), draft.remindAt(), clock.instant());
        return TaskView.of(task);
    }

    @Transactional
    public TaskView complete(UUID id) {
        Task task = require(id);
        task.complete(clock.instant());
        return TaskView.of(task);
    }

    @Transactional
    public TaskView reopen(UUID id) {
        Task task = require(id);
        task.reopen(clock.instant());
        return TaskView.of(task);
    }

    @Transactional
    public void delete(UUID id) {
        repository.delete(require(id));
    }

    @Transactional(readOnly = true)
    public TaskView get(UUID id) {
        return TaskView.of(require(id));
    }

    @Transactional(readOnly = true)
    public List<TaskView> list(Filter filter, int limit) {
        var page = PageRequest.of(0, Math.clamp(limit, 1, MAX_LIST));
        List<Task> tasks = filter == Filter.DONE ? repository.findDone(page) : repository.findOpen(page);
        return tasks.stream().map(TaskView::of).toList();
    }

    /** Tâches ouvertes dont l'échéance tombe avant {@code until} (retards compris). */
    @Transactional(readOnly = true)
    public List<TaskView> openDueBefore(Instant until, int limit) {
        return repository.findOpenDueBefore(until, PageRequest.of(0, Math.clamp(limit, 1, MAX_LIST)))
                .stream().map(TaskView::of).toList();
    }

    @Transactional(readOnly = true)
    List<TaskView> dueReminders(int limit) {
        return repository.findDueReminders(clock.instant(), PageRequest.of(0, limit))
                .stream().map(TaskView::of).toList();
    }

    @Transactional
    void markReminded(UUID id) {
        repository.findById(id).ifPresent(task -> task.markReminded(clock.instant()));
    }

    private Task require(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Tâche " + id + " introuvable"));
    }
}
