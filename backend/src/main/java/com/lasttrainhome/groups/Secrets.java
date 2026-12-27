package com.lasttrainhome.groups;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator;
import org.springframework.security.crypto.keygen.StringKeyGenerator;

/**
 * Creates credentials and invitations, and the hashes that are stored for them.
 *
 * <p>Each secret has 256 random bits. Guessing one from its hash is as hard as guessing the secret,
 * so a plain hash is enough and the slow hashing needed for passwords is not.
 */
public final class Secrets {

    private static final int RANDOM_BYTES = 32;
    private static final StringKeyGenerator GENERATOR =
            new Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(), RANDOM_BYTES);

    private Secrets() {
    }

    static String create() {
        return GENERATOR.generateKey();
    }

    public static String hash(String secret) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java platform provides SHA-256", impossible);
        }
    }

    static boolean matches(String secret, String hash) {
        return MessageDigest.isEqual(hash(secret).getBytes(StandardCharsets.UTF_8), hash.getBytes(StandardCharsets.UTF_8));
    }
}
