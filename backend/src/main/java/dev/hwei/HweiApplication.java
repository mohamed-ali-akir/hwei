package dev.hwei;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// Pas d'utilisateur en mémoire généré par défaut : l'authentification se fait uniquement par jeton d'API.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class HweiApplication {

    public static void main(String[] args) {
        SpringApplication.run(HweiApplication.class, args);
    }
}
