package com.vendora.common.web;

public final class Text {

    private Text() {}

    public static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
