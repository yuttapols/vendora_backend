package com.vendora.common.security;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class PasswordPolicy {

    private static final int MIN_CHARS = 8;
    private static final int MAX = 72;
    private static final Pattern LETTER = Pattern.compile("\\p{L}");
    private static final Pattern DIGIT = Pattern.compile("\\p{Nd}");

    private final Set<String> common = loadCommon();

    public void validate(String password, String email) {
        boolean ok = password != null
                && password.length() >= MIN_CHARS
                && password.length() <= MAX
                && password.getBytes(StandardCharsets.UTF_8).length <= MAX
                && LETTER.matcher(password).find()
                && DIGIT.matcher(password).find()
                && !password.equalsIgnoreCase(email)
                && !common.contains(password.toLowerCase(Locale.ROOT));
        if (!ok) {
            throw new BusinessException(ErrorCode.PASSWORD_POLICY);
        }
    }

    private static Set<String> loadCommon() {
        try (InputStream in = new ClassPathResource("security/common-passwords.txt").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .map(line -> line.trim().toLowerCase(Locale.ROOT))
                    .filter(line -> !line.isEmpty())
                    .collect(Collectors.toUnmodifiableSet());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
