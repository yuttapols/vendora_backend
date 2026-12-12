package com.vendora.company.service;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

// BR-C1.
public final class SlugPolicy {

    public static final String INVALID_FORMAT = "INVALID_FORMAT";
    public static final String RESERVED = "RESERVED";
    public static final String REGEX = "[a-z0-9][a-z0-9-]{1,38}[a-z0-9]";

    private static final Pattern FORMAT = Pattern.compile(REGEX);
    private static final Set<String> RESERVED_WORDS = Set.of(
            "admin", "api", "app", "console", "files", "s", "www", "static", "assets", "login", "signup", "help",
            "support", "vendora", "mail");

    private SlugPolicy() {}

    public static String normalize(String raw) {
        return raw.strip().toLowerCase(Locale.ROOT);
    }

    public static Optional<String> check(String normalized) {
        if (RESERVED_WORDS.contains(normalized)) {
            return Optional.of(RESERVED);
        }
        return FORMAT.matcher(normalized).matches() ? Optional.empty() : Optional.of(INVALID_FORMAT);
    }
}
