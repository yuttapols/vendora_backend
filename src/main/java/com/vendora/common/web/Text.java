package com.vendora.common.web;

public final class Text {

    // Look-alike letters in an email would create a second account that reads the same.
    public static final String ASCII = "\\p{ASCII}*";

    private Text() {}

    public static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
