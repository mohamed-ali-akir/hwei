package dev.hwei.pc;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/pc")
class PcController {

    static final String NAME = "[\\p{L}\\p{N} ._-]{1,64}";

    private final PcCatalog catalog;
    private final Clock clock;

    PcController(PcCatalog catalog, Clock clock) {
        this.catalog = catalog;
        this.clock = clock;
    }

    record Entry(@NotBlank @Pattern(regexp = NAME) String name, @Size(max = 200) String description) {
    }

    /**
     * Les chemins ne sont jamais envoyés : seuls les noms et descriptions quittent le PC.
     * Un élément nul est refusé (400) : il ferait sinon planter la copie du catalogue (500).
     */
    record CatalogRequest(@NotNull @Size(max = 100) List<@NotNull @Valid Entry> projects,
                          @NotNull @Size(max = 50) List<@NotNull @Valid Entry> profiles) {
    }

    @PutMapping("/catalog")
    PcCatalog.Snapshot replace(@Valid @RequestBody CatalogRequest request) {
        catalog.replace(
                request.projects().stream().map(e -> new PcCatalog.Project(e.name(), e.description())).toList(),
                request.profiles().stream().map(e -> new PcCatalog.Profile(e.name(), e.description())).toList(),
                clock.instant());
        return catalog.current();
    }

    @GetMapping("/catalog")
    PcCatalog.Snapshot current() {
        return catalog.current();
    }
}
