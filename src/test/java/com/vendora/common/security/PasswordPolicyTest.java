package com.vendora.common.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class PasswordPolicyTest {

    final PasswordPolicy policy = new PasswordPolicy();

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"abc1234", "onlyletters", "1234567890", "Owner1@Shop.Test"})
    void BR_U2_rejectsShortNoDigitNoLetterAndEqualsEmail(String password) {
        rejected(password);
    }

    @Test
    void BR_U2_rejectsOver72Characters() {
        rejected("a1".repeat(36) + "b");
        accepted("a1".repeat(36));
    }

    @Test
    void BR_U2_thaiPasswordOver72Bytes_rejectedWithPolicyError() {
        rejected("รหัสผ่านยาวมาก".repeat(3) + "1");
    }

    @Test
    void BR_U2_acceptsThaiLettersWithDigit() {
        accepted("ร้านกาแฟ2026");
    }

    @ParameterizedTest
    @ValueSource(strings = {"password1", "Password123", "QWERTY123", "1q2w3e4r"})
    void commonPasswords_rejected(String password) {
        rejected(password);
    }

    private void accepted(String password) {
        assertThatCode(() -> policy.validate(password, "owner1@shop.test")).doesNotThrowAnyException();
    }

    private void rejected(String password) {
        assertThatThrownBy(() -> policy.validate(password, "owner1@shop.test"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        e -> org.assertj.core.api.Assertions.assertThat(e.errorCode())
                                .isEqualTo(ErrorCode.PASSWORD_POLICY));
    }
}
