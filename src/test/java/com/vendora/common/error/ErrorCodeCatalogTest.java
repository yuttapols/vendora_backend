package com.vendora.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ErrorCodeCatalogTest {

    @ParameterizedTest
    @EnumSource(ErrorCode.class)
    void codeFollowsFormatAndHasCause(ErrorCode code) {
        assertThat(code.code()).matches("^ER-00[0-6]-[0-9]{3}$");
        assertThat(code.description()).isNotBlank().doesNotStartWith(code.name());
        assertThat(code.httpStatus().isError()).isTrue();
    }

    @Test
    void codesAreUnique() {
        assertThat(Arrays.stream(ErrorCode.values()).map(ErrorCode::code)).doesNotHaveDuplicates();
    }

    @Test
    void wellKnownCodesNeverChange() {
        assertThat(ErrorCode.VALIDATION.code()).isEqualTo("ER-000-001");
        assertThat(ErrorCode.INVALID_CREDENTIALS.code()).isEqualTo("ER-001-001");
        assertThat(ErrorCode.ACCOUNT_LOCKED.code()).isEqualTo("ER-001-002");
        assertThat(ErrorCode.SLUG_TAKEN.code()).isEqualTo("ER-002-001");
    }

    @Test
    void iteration2Codes() {
        assertThat(ErrorCode.valueOf("STOCK_OUT_OF_RANGE").code()).isEqualTo("ER-003-008");
        assertThat(ErrorCode.valueOf("STOCK_OUT_OF_RANGE").httpStatus().value()).isEqualTo(409);
        assertThat(ErrorCode.valueOf("PERMISSION_DENIED").code()).isEqualTo("ER-001-014");
        assertThat(ErrorCode.valueOf("PERMISSION_DENIED").httpStatus().value()).isEqualTo(403);
        assertThat(ErrorCode.valueOf("CATALOG_LIMIT_REACHED").code()).isEqualTo("ER-003-009");
        assertThat(ErrorCode.valueOf("CATALOG_LIMIT_REACHED").httpStatus().value())
                .isEqualTo(409);
    }
}
