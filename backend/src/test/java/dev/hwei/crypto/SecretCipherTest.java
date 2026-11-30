package dev.hwei.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hwei.common.ServiceUnavailableException;
import dev.hwei.config.HweiProperties;
import dev.hwei.support.LegacySecret;
import org.junit.jupiter.api.Test;

class SecretCipherTest {

    static final String KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    static final String OTHER_KEY = "ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=";
    static final String CONTEXT = "google_account.refresh_token";

    static SecretCipher cipher(String key) {
        return cipher(key, null);
    }

    static SecretCipher cipher(String key, String previousKey) {
        return new SecretCipher(new HweiProperties(null, null, null, null, null, new HweiProperties.Crypto(key, previousKey)));
    }

    @Test
    void chiffrerPuisDechiffrerRedonneLeTexte() {
        var cipher = cipher(KEY);

        String encrypted = cipher.encrypt("refresh-token-é", CONTEXT);

        assertThat(encrypted).matches("v2:[0-9a-f]{8}:.+").doesNotContain("refresh");
        assertThat(cipher.decrypt(encrypted, CONTEXT)).isEqualTo("refresh-token-é");
        assertThat(cipher.needsReencryption(encrypted)).isFalse();
    }

    @Test
    void deuxChiffrementsDuMemeTexteSontDifferents() {
        var cipher = cipher(KEY);

        assertThat(cipher.encrypt("x", CONTEXT)).isNotEqualTo(cipher.encrypt("x", CONTEXT));
    }

    @Test
    void unSecretNeSeDechiffrePasDansUnAutreContexte() {
        var cipher = cipher(KEY);
        String encrypted = cipher.encrypt("secret", CONTEXT);

        assertThatThrownBy(() -> cipher.decrypt(encrypted, "autre_table.autre_colonne"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.encrypt("secret", " ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void uneAutreCleNePeutPasDechiffrer() {
        String encrypted = cipher(KEY).encrypt("secret", CONTEXT);

        assertThatThrownBy(() -> cipher(OTHER_KEY).decrypt(encrypted, CONTEXT)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("autre clé");
    }

    @Test
    void uneDonneeAltereeEstDetectee() {
        var cipher = cipher(KEY);
        String encrypted = cipher.encrypt("secret", CONTEXT);
        char last = encrypted.charAt(encrypted.length() - 2);
        String tampered = encrypted.substring(0, encrypted.length() - 2) + (last == 'A' ? 'B' : 'A') + encrypted.charAt(encrypted.length() - 1);

        assertThatThrownBy(() -> cipher.decrypt(tampered, CONTEXT)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void lAncienFormatSansContexteResteLisibleEtDoitEtreRechiffre() {
        var cipher = cipher(KEY);
        String legacy = LegacySecret.v1("refresh-token", KEY);

        assertThat(cipher.decrypt(legacy, CONTEXT)).isEqualTo("refresh-token");
        assertThat(cipher.needsReencryption(legacy)).isTrue();
    }

    @Test
    void apresUneRotationLAncienneCleDechiffreEncoreEtLeSecretEstARechiffrer() {
        String before = cipher(OTHER_KEY).encrypt("refresh-token", CONTEXT);
        String legacyBefore = LegacySecret.v1("ancien", OTHER_KEY);
        var rotated = cipher(KEY, OTHER_KEY);

        assertThat(rotated.decrypt(before, CONTEXT)).isEqualTo("refresh-token");
        assertThat(rotated.decrypt(legacyBefore, CONTEXT)).isEqualTo("ancien");
        assertThat(rotated.needsReencryption(before)).isTrue();
        String after = rotated.encrypt("refresh-token", CONTEXT);
        assertThat(rotated.needsReencryption(after)).isFalse();
        assertThat(cipher(KEY).decrypt(after, CONTEXT)).isEqualTo("refresh-token");
    }

    @Test
    void unFormatInconnuEstRefuse() {
        var cipher = cipher(KEY);

        assertThatThrownBy(() -> cipher.decrypt("en clair", CONTEXT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cipher.decrypt("v2:sans-fin", CONTEXT)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void uneCleDeMauvaiseTailleEmpecheLeDemarrage() {
        assertThatThrownBy(() -> cipher("dHJvcC1jb3VydGU=")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 octets");
        assertThatThrownBy(() -> cipher(KEY, "dHJvcC1jb3VydGU=")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HWEI_ENCRYPTION_KEY_PREVIOUS");
    }

    @Test
    void sansCleLeChiffrementEstIndisponibleAvecUnMessageClair() {
        var cipher = cipher("");

        assertThat(cipher.available()).isFalse();
        assertThatThrownBy(() -> cipher.encrypt("x", CONTEXT)).isInstanceOf(ServiceUnavailableException.class)
                .hasMessageContaining("HWEI_ENCRYPTION_KEY");
    }
}
