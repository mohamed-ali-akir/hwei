package dev.hwei.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hwei.google.GmailClient.OutgoingMail;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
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

    @Test
    void lesEntitesHtmlNeSontDecodeesQuUneFois() {
        var json = JsonMapper.builder().build();
        // « &amp;lt;b&amp;gt; » est le texte « &lt;b&gt; » écrit dans le mail : il ne doit pas devenir une balise.
        String html = Base64.getUrlEncoder().encodeToString(
                "<p>Tape &amp;lt;b&amp;gt; &amp; &lt;i&gt;</p>".getBytes(StandardCharsets.UTF_8));
        var part = json.readTree("{\"mimeType\":\"text/html\",\"body\":{\"data\":\"" + html + "\"}}");

        assertThat(GmailClient.extractText(part)).isEqualTo("Tape &lt;b&gt; & <i>");
    }

    @Test
    void unLotNeGardeQueLesReponses200DesMailsDemandes() {
        var json = JsonMapper.builder().build();
        // Limite entre guillemets dans l'en-tête, parties en erreur, intruse ou illisible.
        String body = "--b-1\r\nContent-Type: application/http\r\nContent-ID: <response-item0>\r\n\r\n"
                + "HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
                + "{\"id\":\"m1\",\"snippet\":\"Réunion\"}\r\n"
                + "--b-1\r\nContent-Type: application/http\r\n\r\n"
                + "HTTP/1.1 429 Too Many Requests\r\nContent-Type: application/json\r\n\r\n{\"id\":\"m2\"}\r\n"
                + "--b-1\r\nContent-Type: application/http\r\n\r\n"
                + "HTTP/1.1 200 OK\r\n\r\n{\"id\":\"intrus\"}\r\n"
                + "--b-1\r\nContent-Type: application/http\r\n\r\n"
                + "HTTP/1.1 200 OK\r\n\r\n{pas du json\r\n"
                + "--b-1--\r\n";

        var found = GmailClient.parseBatch(MediaType.parseMediaType("multipart/mixed; boundary=\"b-1\""), body,
                Set.of("m1", "m2", "m3"), json);

        assertThat(found).containsOnlyKeys("m1");
        assertThat(found.get("m1").path("snippet").asString()).isEqualTo("Réunion");
        assertThat(GmailClient.parseBatch(MediaType.parseMediaType("multipart/mixed"), body, Set.of("m1"), json))
                .isEmpty();
    }
}
