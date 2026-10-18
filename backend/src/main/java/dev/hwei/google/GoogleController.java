package dev.hwei.google;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

@RestController
@RequestMapping("/api/v1/integrations/google")
class GoogleController {

    private static final Logger log = LoggerFactory.getLogger(GoogleController.class);

    private final GoogleAuthService auth;

    GoogleController(GoogleAuthService auth) {
        this.auth = auth;
    }

    @GetMapping
    GoogleAuthService.Status status() {
        return auth.status();
    }

    /** L'appli PC ouvre l'URL renvoyée dans le navigateur. */
    @PostMapping("/connect")
    Map<String, String> connect() {
        return Map.of("authorizationUrl", auth.startAuthorization());
    }

    @DeleteMapping
    ResponseEntity<Void> disconnect() {
        auth.disconnect();
        return ResponseEntity.noContent().build();
    }

    /** Page de retour affichée dans le navigateur après l'autorisation (publique, protégée par {@code state}). */
    @GetMapping(value = "/callback", produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> callback(@RequestParam(required = false) String code,
                                    @RequestParam(required = false) String state,
                                    @RequestParam(required = false) String error) {
        if (error != null || code == null) {
            return page(400, "Connexion annulée", "Google n'a pas autorisé Hwei. Tu peux fermer cet onglet.");
        }
        try {
            var status = auth.completeAuthorization(code, state);
            String who = status.email() == null ? "" : " (" + status.email() + ")";
            return page(200, "Google connecté", "Hwei a accès à ton agenda et à tes mails" + who
                    + ". Tu peux fermer cet onglet.");
        } catch (IllegalArgumentException e) {
            return page(400, "Lien expiré", e.getMessage());
        } catch (RuntimeException e) {
            log.warn("Échec de la connexion Google", e);
            return page(502, "Échec de la connexion", "La connexion à Google a échoué. Réessaie depuis Hwei.");
        }
    }

    private static ResponseEntity<String> page(int status, String title, String message) {
        String html = """
                <!doctype html><html lang="fr"><head><meta charset="utf-8"><title>Hwei</title>
                <style>body{font-family:system-ui,sans-serif;background:#0f1117;color:#e8e9ee;display:grid;
                place-items:center;height:100vh;margin:0}main{max-width:28rem;text-align:center}
                h1{color:#8b7cf6}</style></head><body><main><h1>%s</h1><p>%s</p></main></body></html>"""
                .formatted(HtmlUtils.htmlEscape(title, "UTF-8"), HtmlUtils.htmlEscape(message, "UTF-8"));
        return ResponseEntity.status(status)
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'")
                .contentType(MediaType.TEXT_HTML)
                .body(html);
    }
}
