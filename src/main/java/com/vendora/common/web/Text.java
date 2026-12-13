package com.vendora.common.web;

public final class Text {

    // Look-alike letters in an email would create a second account that reads the same.
    public static final String ASCII = "\\p{ASCII}*";

    // No control characters (\p{Cc}) anywhere in a text field (design ITER2 §2).
    public static final String NO_CONTROL = "\\P{Cc}*";

    private Text() {}

    // Escapes LIKE wildcards so user text matches literally; use with ESCAPE '\\'.
    public static String likeContains(String value) {
        String escaped = value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }

    public static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
