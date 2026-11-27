package com.rayler.license;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

/** License-key format and one-way storage codec compatible with the Python platform. */
public final class LicenseKeyCodec {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private LicenseKeyCodec() {
    }

    public static String generate(String prefix) {
        String safePrefix = (prefix == null || prefix.isBlank() ? "RC" : prefix.trim().toUpperCase());
        StringBuilder key = new StringBuilder(safePrefix);
        for (int block = 0; block < 4; block++) {
            key.append('-');
            for (int i = 0; i < 4; i++) {
                key.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
        }
        return key.toString();
    }

    public static String hash(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new IllegalArgumentException("license_key_required");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(rawKey.trim().toUpperCase().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
