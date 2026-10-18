package dev.hwei.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hwei.google.GmailClient.OutgoingMail;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class GmailClientTest {

    @Test
    void unSujetAccentueEstEncodeEnRfc2047() {
        String mime = GmailClient.toMime(new OutgoingMail(List.of("a@b.fr"), "Réunion de lundi", "Corps", null, null, null));

        String encoded = "=?UTF-8?B?" + Base64.getEncoder().encodeToString("Réunion de lundi".getBytes(StandardCharsets.UTF_8)) + "?=";
        assertThat(mime).contains("Subject: " + encoded).contains("Content-Type: text/plain; charset=UTF-8");
    }

    @Test
    void unRetourALaLigneDansLeSujetNePeutPasAjouterDEnTete() {
        String mime = GmailClient.toMime(new OutgoingMail(List.of("a@b.fr"), "Salut\r\nBcc: espion@x.fr", "Corps",
                null, null, null));

        assertThat(mime.lines()).noneMatch(line -> line.startsWith("Bcc:"));
    }

    @Test
    void uneAdresseAvecRetourALaLigneEstRefusee() {
        assertThatThrownBy(() -> GmailClient.toMime(new OutgoingMail(List.of("a@b.fr\nBcc: x@y.fr"), "s", "b",
                null, null, null))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void leTexteEstExtraitDuHtmlSiAucunePartieTexte() {
        var json = JsonMapper.builder().build();
        String html = Base64.getUrlEncoder().encodeToString(
                "<html><style>p{}</style><p>Bonjour&nbsp;Ali</p><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8));
        var part = json.readTree("{\"mimeType\":\"multipart/alternative\",\"parts\":[{\"mimeType\":\"text/html\","
                + "\"body\":{\"data\":\"" + html + "\"}}]}");

        assertThat(GmailClient.extractText(part)).isEqualTo("Bonjour Ali");
    }
}
