package dev.hwei.crypto;

import dev.hwei.common.ServiceUnavailableException;
import dev.hwei.config.HweiProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Chiffre les secrets stockés en base (jetons OAuth) en AES-256-GCM.
 * Format : {@code v1:} + Base64(IV de 12 octets ‖ texte chiffré ‖ tag de 16 octets).
 * Le préfixe de version permettra de changer d'algorithme ou de clé sans casser l'existant.
 */
@Component
public class SecretCipher {

    private static final String VERSION = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final SecretKey key;

    public SecretCipher(HweiProperties properties) {
        this.key = parseKey(properties.crypto().key());
    }

    public boolean available() {
        return key != null;
    }

    public String encrypt(String plaintext) {
        SecretKey k = requireKey();
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, k, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
            return VERSION + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Chiffrement impossible", e);
        }
    }

    public String decrypt(String stored) {
        SecretKey k = requireKey();
        if (stored == null || !stored.startsWith(VERSION)) {
            throw new IllegalArgumentException("Format de secret chiffré inconnu");
        }
        byte[] data = Base64.getDecoder().decode(stored.substring(VERSION.length()));
        if (data.length <= IV_BYTES) {
            throw new IllegalArgumentException("Secret chiffré tronqué");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES));
            byte[] plain = cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            // Mauvaise clé ou donnée altérée : le tag GCM ne correspond pas.
            throw new IllegalStateException("Déchiffrement impossible : la clé HWEI_ENCRYPTION_KEY a-t-elle changé ?", e);
        }
    }

    private SecretKey requireKey() {
        if (key == null) {
            throw new ServiceUnavailableException(
                    "HWEI_ENCRYPTION_KEY n'est pas définie (32 octets en Base64, ex. : openssl rand -base64 32)");
        }
        return key;
    }

    private static SecretKey parseKey(String base64) {
        if (base64 == null || base64.isBlank()) {
            return null;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("HWEI_ENCRYPTION_KEY n'est pas du Base64 valide", e);
        }
        if (bytes.length != 32) {
            throw new IllegalStateException("HWEI_ENCRYPTION_KEY doit faire 32 octets (256 bits), pas " + bytes.length);
        }
        return new SecretKeySpec(bytes, "AES");
    }
}
