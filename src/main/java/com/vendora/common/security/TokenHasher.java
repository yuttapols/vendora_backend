package com.vendora.common.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

public final class TokenHasher {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern OPAQUE = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Pattern PUBLIC = Pattern.compile("[A-Za-z0-9_-]{32}");

    private TokenHasher() {}

    public static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // 43 characters: QR tokens and one-time links.
    public static String newOpaqueToken() {
        return random(32);
    }

    // 32 characters: the size of bills.public_token and orders.public_token.
    public static String newPublicToken() {
        return random(24);
    }

    // Checked before any query, so garbage in a URL costs nothing.
    public static boolean isOpaqueToken(String value) {
        return value != null && OPAQUE.matcher(value).matches();
    }

    public static boolean isPublicToken(String value) {
        return value != null && PUBLIC.matcher(value).matches();
    }

    private static String random(int size) {
        byte[] bytes = new byte[size];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
