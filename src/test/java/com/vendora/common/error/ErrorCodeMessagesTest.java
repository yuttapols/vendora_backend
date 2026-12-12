package com.vendora.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class ErrorCodeMessagesTest extends AbstractIntegrationTest {

    @ParameterizedTest
    @EnumSource(ErrorCode.class)
    void everyErrorCodeHasThaiAndEnglishMessageInDb(ErrorCode code) {
        assertThat(localesOf(code.messageKey())).containsExactlyInAnyOrder("th", "en");
    }

    @ParameterizedTest
    @ValueSource(strings = {"400", "401", "403", "404", "405", "413", "415", "500", "503"})
    void systemMessagesExistInDb(String status) {
        assertThat(localesOf("error.system." + status)).containsExactlyInAnyOrder("th", "en");
    }

    @Test
    void everyDbKeyHasBothLocales() {
        List<String> incomplete = jdbc.sql("""
                        SELECT message_key FROM app_messages
                        GROUP BY message_key HAVING count(DISTINCT locale) <> 2
                        """).query(String.class).list();
        assertThat(incomplete).isEmpty();
    }

    @Test
    void fallbackPropertiesContainEveryDbKey() throws IOException {
        Set<String> dbKeys = Set.copyOf(jdbc.sql("SELECT DISTINCT message_key FROM app_messages")
                .query(String.class)
                .list());
        for (String locale : List.of("th", "en")) {
            Properties props = new Properties();
            try (var in = getClass().getResourceAsStream("/messages_" + locale + ".properties")) {
                props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            assertThat(props.stringPropertyNames()).as(locale).containsAll(dbKeys);
        }
    }

    private List<String> localesOf(String key) {
        return jdbc.sql("SELECT locale FROM app_messages WHERE message_key = :key")
                .param("key", key)
                .query(String.class)
                .list();
    }
}
