package com.vendora.company;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.company.service.SlugPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SlugPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {" Vendora-Coffee ", "VENDORA-COFFEE"})
    void normalize_trimsAndLowercases(String raw) {
        assertThat(SlugPolicy.normalize(raw)).isEqualTo("vendora-coffee");
    }

    @Test
    void BR_C1_validSlugs() {
        for (String slug : new String[] {"abc", "a1b", "my-shop-2", "a".repeat(40)}) {
            assertThat(SlugPolicy.check(slug)).as(slug).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "ab",
                "-abc",
                "abc-",
                "a_b_c",
                "ร้านกาแฟ",
                "abc\n",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
            })
    void BR_C1_invalidFormat(String slug) {
        assertThat(SlugPolicy.check(slug)).contains("INVALID_FORMAT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin", "API", "console", "vendora", "s"})
    void BR_C1_reserved(String raw) {
        assertThat(SlugPolicy.check(SlugPolicy.normalize(raw))).contains("RESERVED");
    }
}
