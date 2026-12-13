package com.vendora.common.security;

public final class Masking {

    private Masking() {}

    public static String email(String email) {
        int at = email.indexOf('@');
        return at <= 0 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }

    // 0812345678 -> 081-xxx-5678
    public static String phone(String phone) {
        return phone.length() < 9 ? "***" : phone.substring(0, 3) + "-xxx-" + phone.substring(phone.length() - 4);
    }
}
