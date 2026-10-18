package dev.hwei.action;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/actions")
class ActionController {

    private final ActionService service;

    ActionController(ActionService service) {
        this.service = service;
    }

    record DesktopResult(@NotNull Boolean success, @Size(max = 4000) String detail) {
    }

    /** Actions en attente de décision, ou confirmées et en cours d'exécution. */
    @GetMapping
    List<PendingActionView> open(@RequestParam(defaultValue = "false") boolean desktopApproved) {
        return desktopApproved ? service.approvedForDesktop() : service.listOpen();
    }

    @GetMapping("/{id}")
    PendingActionView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/{id}/approve")
    PendingActionView approve(@PathVariable UUID id) {
        return service.approve(id);
    }

    @PostMapping("/{id}/reject")
    PendingActionView reject(@PathVariable UUID id) {
        return service.reject(id);
    }

    @PostMapping("/{id}/result")
    PendingActionView result(@PathVariable UUID id, @Valid @RequestBody DesktopResult result) {
        return service.reportDesktopResult(id, result.success(), result.detail());
    }
}
