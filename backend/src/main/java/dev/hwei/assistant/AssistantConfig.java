package dev.hwei.assistant;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class AssistantConfig {

    @Bean
    Assistant assistant() {
        return new OfflineAssistant();
    }
}
