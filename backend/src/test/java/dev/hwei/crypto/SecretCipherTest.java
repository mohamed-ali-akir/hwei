package dev.hwei.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hwei.common.ServiceUnavailableException;
import dev.hwei.config.HweiProperties;
import org.junit.jupiter.api.Test;

class SecretCipherTest {

    static final String KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    static final String OTHER_KEY = "ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=";

    static SecretCipher cipher(String key) {
        return new SecretCipher(new HweiProperties(null, null, null, null, null, new HweiProperties.Crypto(key)));
    }

    @Test
    void chiffrerPuisDechiffrerRedonneLeTexte() {
        var cipher = cipher(KEY);

        String encrypted = cipher.encrypt("refresh-token-é");

        assertThat(encrypted).startsWith("v1:").doesNotContain("refresh");
        assertThat(cipher.decrypt(encrypted)).isEqualTo("refresh-token-é");
    }

    @Test
    void deuxChiffrementsDuMemeTexteSontDifferents() {
        var cipher = cipher(KEY);

        assertThat(cipher.encrypt("x")).isNotEqualTo(cipher.encrypt("x"));
    }

    @Test
    void uneAutreCleNePeutPasDechiffrer() {
        String encrypted = cipher(KEY).encrypt("secret");

        assertThatThrownBy(() -> cipher(OTHER_KEY).decrypt(encrypted)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void uneDonneeAltereeEstDetectee() {
        var cipher = cipher(KEY);
        String encrypted = cipher.encrypt("secret");
        char last = encrypted.charAt(encrypted.length() - 2);
        String tampered = encrypted.substring(0, encrypted.length() - 2) + (last == 'A' ? 'B' : 'A') + encrypted.charAt(encrypted.length() - 1);

        assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void uneCleDeMauvaiseTailleEmpecheLeDemarrage() {
        assertThatThrownBy(() -> cipher("dHJvcC1jb3VydGU=")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 octets");
    }

    @Test
    void sansCleLeChiffrementEstIndisponibleAvecUnMessageClair() {
        var cipher = cipher("");

        assertThat(cipher.available()).isFalse();
        assertThatThrownBy(() -> cipher.encrypt("x")).isInstanceOf(ServiceUnavailableException.class)
                .hasMessageContaining("HWEI_ENCRYPTION_KEY");
    }
}
