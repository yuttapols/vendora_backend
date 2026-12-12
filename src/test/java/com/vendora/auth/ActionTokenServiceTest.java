package com.vendora.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.ActionPurpose;
import com.vendora.common.security.ActionTokenService;
import com.vendora.common.security.ActionTokenService.ActionTokenClaim;
import com.vendora.common.security.PrincipalType;
import com.vendora.support.AbstractIntegrationTest;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ActionTokenServiceTest extends AbstractIntegrationTest {

    @Autowired
    ActionTokenService tokens;

    @Test
    void consume_onceOnly() {
        String raw = tokens.create(PrincipalType.STAFF, 7, ActionPurpose.INVITE);
        assertThat(tokens.consume(raw, ActionPurpose.INVITE)).isEqualTo(new ActionTokenClaim(PrincipalType.STAFF, 7));
        invalid(raw, ActionPurpose.INVITE);
    }

    @Test
    void rawToken_isNotStored() {
        String raw = tokens.create(PrincipalType.STAFF, 7, ActionPurpose.INVITE);
        assertThat(jdbc.sql("SELECT token_hash FROM action_tokens")
                        .query(String.class)
                        .single())
                .isNotEqualTo(raw);
    }

    @Test
    void expired_inviteAfter72h_invalid() {
        String raw = tokens.create(PrincipalType.STAFF, 7, ActionPurpose.INVITE);
        clock.advance(Duration.ofHours(72));
        invalid(raw, ActionPurpose.INVITE);
    }

    @Test
    void lifetimes_followPurpose() {
        String reset = tokens.create(PrincipalType.STAFF, 7, ActionPurpose.RESET_PASSWORD);
        String verify = tokens.create(PrincipalType.STAFF, 7, ActionPurpose.VERIFY_EMAIL);
        clock.advance(Duration.ofMinutes(30));
        invalid(reset, ActionPurpose.RESET_PASSWORD);
        clock.advance(Duration.ofHours(23));
        assertThat(tokens.consume(verify, ActionPurpose.VERIFY_EMAIL).principalId())
                .isEqualTo(7);
    }

    @Test
    void newResetToken_invalidatesPrevious() {
        String first = tokens.create(PrincipalType.STAFF, 7, ActionPurpose.RESET_PASSWORD);
        String otherUser = tokens.create(PrincipalType.STAFF, 8, ActionPurpose.RESET_PASSWORD);
        String second = tokens.create(PrincipalType.STAFF, 7, ActionPurpose.RESET_PASSWORD);
        invalid(first, ActionPurpose.RESET_PASSWORD);
        tokens.consume(second, ActionPurpose.RESET_PASSWORD);
        tokens.consume(otherUser, ActionPurpose.RESET_PASSWORD);
    }

    @Test
    void wrongPurpose_invalid_andTokenStaysUsable() {
        String raw = tokens.create(PrincipalType.STAFF, 7, ActionPurpose.INVITE);
        invalid(raw, ActionPurpose.RESET_PASSWORD);
        tokens.consume(raw, ActionPurpose.INVITE);
    }

    @Test
    void unknownToken_invalid() {
        invalid("nope", ActionPurpose.INVITE);
    }

    private void invalid(String raw, ActionPurpose purpose) {
        assertThatThrownBy(() -> tokens.consume(raw, purpose))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.ACTION_TOKEN_INVALID));
    }
}
