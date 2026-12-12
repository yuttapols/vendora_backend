package com.vendora.auth.service;

import com.vendora.common.config.VendoraProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.web.util.WebUtils;

// BR-U7: identifies a guest's own orders on this device. Value is "uuid.signature".
@Service
public class GuestCookieService {

    public static final String COOKIE = "vg";
    private static final Duration MAX_AGE = Duration.ofDays(90);
    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public GuestCookieService(VendoraProperties props) {
        this.key = new SecretKeySpec(Base64.getDecoder().decode(props.security().guestCookieSecret()), ALGORITHM);
    }

    public UUID ensure(HttpServletRequest request, HttpServletResponse response) {
        return read(request).orElseGet(() -> {
            UUID id = UUID.randomUUID();
            response.addHeader(
                    HttpHeaders.SET_COOKIE,
                    ResponseCookie.from(COOKIE, id + "." + sign(id.toString()))
                            .httpOnly(true)
                            .secure(true)
                            .sameSite("Lax")
                            .path("/")
                            .maxAge(MAX_AGE)
                            .build()
                            .toString());
            return id;
        });
    }

    public Optional<UUID> read(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, COOKIE);
        if (cookie == null) {
            return Optional.empty();
        }
        String value = cookie.getValue();
        int dot = value.indexOf('.');
        if (dot < 0) {
            return Optional.empty();
        }
        String id = value.substring(0, dot);
        boolean valid = MessageDigest.isEqual(
                sign(id).getBytes(StandardCharsets.UTF_8),
                value.substring(dot + 1).getBytes(StandardCharsets.UTF_8));
        return valid ? Optional.of(UUID.fromString(id)) : Optional.empty();
    }

    private String sign(String id) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(mac.doFinal(id.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC is not available", e);
        }
    }
}
