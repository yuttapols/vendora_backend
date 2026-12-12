package com.vendora.common.web;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;

class CookieRequestGuardTest {

    @Test
    void sameOriginWithMarkerHeader_passes() {
        CookieRequestGuard guard = guard("prod");
        assertThatCode(() -> guard.require(request("https://vendora.app", "vendora")))
                .doesNotThrowAnyException();
    }

    @Test
    void foreignOrigin_denied() {
        assertThatThrownBy(() -> guard("prod").require(request("https://evil.example", "vendora")))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void missingMarkerHeader_denied() {
        assertThatThrownBy(() -> guard("prod").require(request("https://vendora.app", null)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void localhostOrigin_onlyAllowedInDev() {
        assertThatCode(() -> guard("dev").require(request("http://localhost:5173", "vendora")))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> guard("prod").require(request("http://localhost:5173", "vendora")))
                .isInstanceOf(AccessDeniedException.class);
    }

    private static CookieRequestGuard guard(String profile) {
        MockEnvironment env = new MockEnvironment().withProperty("vendora.base-domain", "vendora.app");
        env.setActiveProfiles(profile);
        return new CookieRequestGuard(env);
    }

    private static MockHttpServletRequest request(String origin, String requestedWith) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        request.addHeader("Origin", origin);
        if (requestedWith != null) {
            request.addHeader("X-Requested-With", requestedWith);
        }
        return request;
    }
}
