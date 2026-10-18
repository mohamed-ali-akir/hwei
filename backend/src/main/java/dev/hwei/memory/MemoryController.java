package dev.hwei.memory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** « Ce que Hwei sait de moi » : consulter, corriger et supprimer ses souvenirs (droit d'accès RGPD). */
@RestController
@RequestMapping("/api/v1/memories")
class MemoryController {

    private final MemoryService service;

    MemoryController(MemoryService service) {
        this.service = service;
    }

    record MemoryRequest(@NotBlank @Size(max = MemoryFact.CONTENT_MAX) String content, MemoryCategory category) {
    }

    @GetMapping
    List<MemoryService.MemoryView> list(@RequestParam(required = false) String q,
                                        @RequestParam(defaultValue = "500") int limit) {
        return q == null || q.isBlank() ? service.list(limit) : service.search(q, Math.min(limit, 50));
    }

    @PutMapping("/{id}")
    MemoryService.MemoryView update(@PathVariable UUID id, @Valid @RequestBody MemoryRequest request) {
        return service.update(id, request.content(),
                request.category() == null ? MemoryCategory.AUTRE : request.category());
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.forget(id);
        return ResponseEntity.noContent().build();
    }
}
