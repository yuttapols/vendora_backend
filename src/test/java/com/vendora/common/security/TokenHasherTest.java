package com.vendora.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TokenHasherTest {

    @Test
    void sha256Hex_isStable64LowercaseHex() {
        assertThat(TokenHasher.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void newOpaqueToken_is32BytesBase64UrlWithoutPadding() {
        String token = TokenHasher.newOpaqueToken();
        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(TokenHasher.newOpaqueToken()).isNotEqualTo(token);
    }
}
