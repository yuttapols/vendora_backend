package com.vendora.common.security;

public final class Masking {

    private Masking() {}

    public static String email(String email) {
        int at = email.indexOf('@');
        return at <= 0 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }
}
