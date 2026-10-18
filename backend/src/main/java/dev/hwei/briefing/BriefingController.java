package dev.hwei.briefing;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/briefing")
class BriefingController {

    private final BriefingService service;

    BriefingController(BriefingService service) {
        this.service = service;
    }

    /** @param summary ajoute un résumé rédigé par l'IA (un appel au modèle) */
    @GetMapping
    BriefingService.Briefing today(@RequestParam(defaultValue = "false") boolean summary) {
        return service.today(summary);
    }
}
