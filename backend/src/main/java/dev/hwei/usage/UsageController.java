package dev.hwei.usage;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/usage")
class UsageController {

    private final UsageService service;

    UsageController(UsageService service) {
        this.service = service;
    }

    @GetMapping
    UsageService.MonthlyUsage currentMonth() {
        return service.currentMonth();
    }
}
