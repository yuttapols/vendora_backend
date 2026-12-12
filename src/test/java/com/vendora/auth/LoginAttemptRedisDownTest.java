package com.vendora.auth;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.auth.service.LoginAttemptService;
import com.vendora.common.config.VendoraProperties;
import com.vendora.common.error.ServiceUnavailableException;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.DeadRedis;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class LoginAttemptRedisDownTest extends AbstractIntegrationTest {

    @Autowired
    VendoraProperties props;

    @Test
    void guessesAreNeverAllowedUncounted() {
        LettuceConnectionFactory dead = DeadRedis.connectionFactory();
        try {
            LoginAttemptService service = new LoginAttemptService(new StringRedisTemplate(dead), props, clock);
            assertThatThrownBy(() -> service.checkNotLocked("a@a.test", "203.0.113.1"))
                    .isInstanceOf(ServiceUnavailableException.class);
            assertThatThrownBy(() -> service.recordFailure("a@a.test", "203.0.113.1"))
                    .isInstanceOf(ServiceUnavailableException.class);
            assertThatCode(() -> service.reset("a@a.test")).doesNotThrowAnyException();
        } finally {
            dead.destroy();
        }
    }
}
