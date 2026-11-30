package dev.hwei.crypto;

import dev.hwei.common.ServiceUnavailableException;
import dev.hwei.config.HweiProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Chiffre les secrets stockés en base (jetons OAuth) en AES-256-GCM.
 *
 * <p>Format actuel : {@code v2:<clé>:} + Base64(IV de 12 octets ‖ texte chiffré ‖ tag de 16 octets), où
 * {@code <clé>} est l'empreinte courte de la clé utilisée (8 caractères hexadécimaux du SHA-256 de la
 * clé, sans rien révéler d'elle) et où le tag couvre aussi un contexte (AAD), par exemple
 * {@code google_account.refresh_token} : un secret recopié dans une autre colonne ne se déchiffre plus.
 *
 * <p>Rotation : la nouvelle clé va dans {@code HWEI_ENCRYPTION_KEY}, l'ancienne dans
 * {@code HWEI_ENCRYPTION_KEY_PREVIOUS} le temps d'un redémarrage ; les secrets lus avec l'ancienne
 * clé, ou encore à l'ancien format {@code v1:} (sans contexte), sont rechiffrés par leur propriétaire
 * (voir {@link #needsReencryption}).
 */
@Component
public class SecretCipher {

    private static final String V1 = "v1:";
    private static final String V2 = "v2:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final SecretKey key;
    private final String keyId;
    private final SecretKey previousKey;
    private final String previousKeyId;

    public SecretCipher(HweiProperties properties) {
        this.key = parseKey(properties.crypto().key(), "HWEI_ENCRYPTION_KEY");
        this.keyId = key == null ? null : keyId(key);
        this.previousKey = parseKey(properties.crypto().previousKey(), "HWEI_ENCRYPTION_KEY_PREVIOUS");
        this.previousKeyId = previousKey == null ? null : keyId(previousKey);
    }

    public boolean available() {
        return key != null;
    }

    /** @param context ce que protège le secret (table et colonne), lié au chiffré par le tag GCM */
    public String encrypt(String plaintext, String context) {
        SecretKey k = requireKey();
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, k, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(context));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
            return V2 + keyId + ":" + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Chiffrement impossible", e);
        }
    }

    /** Déchiffre un secret au format actuel ou à l'ancien format {@code v1:}, avec la clé actuelle ou la précédente. */
    public String decrypt(String stored, String context) {
        requireKey();
        if (stored != null && stored.startsWith(V2)) {
            int end = stored.indexOf(':', V2.length());
            if (end < 0) {
                throw new IllegalArgumentException("Format de secret chiffré inconnu");
            }
            String id = stored.substring(V2.length(), end);
            SecretKey k = id.equals(keyId) ? key : id.equals(previousKeyId) ? previousKey : null;
            if (k == null) {
                throw new IllegalStateException(
                        "Déchiffrement impossible : ce secret a été chiffré avec une autre clé que HWEI_ENCRYPTION_KEY"
                                + " (ou HWEI_ENCRYPTION_KEY_PREVIOUS)");
            }
            return open(k, payload(stored.substring(end + 1)), aad(context));
        }
        if (stored != null && stored.startsWith(V1)) {
            byte[] data = payload(stored.substring(V1.length()));
            try {
                return open(key, data, null);
            } catch (IllegalStateException e) {
                if (previousKey == null) {
                    throw e;
                }
                return open(previousKey, data, null);
            }
        }
        throw new IllegalArgumentException("Format de secret chiffré inconnu");
    }

    /** Vrai si le secret n'est pas au format actuel avec la clé actuelle : il faut le rechiffrer. */
    public boolean needsReencryption(String stored) {
        return keyId != null && (stored == null || !stored.startsWith(V2 + keyId + ":"));
    }

    private static byte[] payload(String base64) {
        byte[] data = Base64.getDecoder().decode(base64);
        if (data.length <= IV_BYTES) {
            throw new IllegalArgumentException("Secret chiffré tronqué");
        }
        return data;
    }

    private static String open(SecretKey k, byte[] data, byte[] aad) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES));
            if (aad != null) {
                cipher.updateAAD(aad);
            }
            byte[] plain = cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            // Mauvaise clé, mauvais contexte ou donnée altérée : le tag GCM ne correspond pas.
            throw new IllegalStateException("Déchiffrement impossible : la clé HWEI_ENCRYPTION_KEY a-t-elle changé ?", e);
        }
    }

    private static byte[] aad(String context) {
        if (context == null || context.isBlank()) {
            throw new IllegalArgumentException("Un secret chiffré doit indiquer ce qu'il protège");
        }
        return ("hwei:" + context).getBytes(StandardCharsets.UTF_8);
    }

    private static String keyId(SecretKey k) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(k.getEncoded());
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }

    private SecretKey requireKey() {
        if (key == null) {
            throw new ServiceUnavailableException(
                    "HWEI_ENCRYPTION_KEY n'est pas définie (32 octets en Base64, ex. : openssl rand -base64 32)");
        }
        return key;
    }

    private static SecretKey parseKey(String base64, String name) {
        if (base64 == null || base64.isBlank()) {
            return null;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(name + " n'est pas du Base64 valide", e);
        }
        if (bytes.length != 32) {
            throw new IllegalStateException(name + " doit faire 32 octets (256 bits), pas " + bytes.length);
        }
        return new SecretKeySpec(bytes, "AES");
    }
}
