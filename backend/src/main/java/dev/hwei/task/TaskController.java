package dev.hwei.task;

import dev.hwei.task.TaskService.TaskDraft;
import dev.hwei.task.TaskService.TaskView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tasks")
class TaskController {

    private final TaskService service;

    TaskController(TaskService service) {
        this.service = service;
    }

    record TaskRequest(
            @NotBlank @Size(max = Task.TITLE_MAX) String title,
            @Size(max = Task.NOTES_MAX) String notes,
            Instant dueAt,
            Instant remindAt
    ) {
        TaskDraft toDraft() {
            return new TaskDraft(title, notes, dueAt, remindAt);
        }
    }

    @GetMapping
    List<TaskView> list(@RequestParam(defaultValue = "OPEN") TaskService.Filter filter,
                        @RequestParam(defaultValue = "100") int limit) {
        return service.list(filter, limit);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TaskView create(@Valid @RequestBody TaskRequest request) {
        return service.create(request.toDraft());
    }

    @PutMapping("/{id}")
    TaskView update(@PathVariable UUID id, @Valid @RequestBody TaskRequest request) {
        return service.update(id, request.toDraft());
    }

    @PostMapping("/{id}/complete")
    TaskView complete(@PathVariable UUID id) {
        return service.complete(id);
    }

    @PostMapping("/{id}/reopen")
    TaskView reopen(@PathVariable UUID id) {
        return service.reopen(id);
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
