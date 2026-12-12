package com.vendora.common.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;

class DbMessageSourceTest extends AbstractIntegrationTest {

    private static final Locale TH = Locale.forLanguageTag("th");

    @Autowired
    MessageSource messageSource;

    @Autowired
    DbMessageSource dbMessageSource;

    @AfterEach
    void restore() {
        jdbc.sql(
                        "UPDATE app_messages SET message = 'บันทึกข้อมูลเรียบร้อย' WHERE message_key = 'success.saved' AND locale = 'th'")
                .update();
        dbMessageSource.reload();
    }

    @Test
    void messageSourceBeanIsDbBacked() {
        assertThat(messageSource).isSameAs(dbMessageSource);
    }

    @Test
    void dbMessageOverridesPropertiesFallback() {
        jdbc.sql(
                        "UPDATE app_messages SET message = 'บันทึกแล้วจ้า' WHERE message_key = 'success.saved' AND locale = 'th'")
                .update();
        dbMessageSource.reload();
        assertThat(messageSource.getMessage("success.saved", null, TH)).isEqualTo("บันทึกแล้วจ้า");
    }

    @Test
    void missingInDb_fallsBackToProperties() {
        jdbc.sql("DELETE FROM app_messages WHERE message_key = 'success.deleted'")
                .update();
        dbMessageSource.reload();
        assertThat(messageSource.getMessage("success.deleted", null, TH)).isEqualTo("ลบข้อมูลเรียบร้อย");
        jdbc.sql("""
                        INSERT INTO app_messages (message_key, locale, category, message) VALUES
                        ('success.deleted', 'th', 'SUCCESS', 'ลบข้อมูลเรียบร้อย'),
                        ('success.deleted', 'en', 'SUCCESS', 'Deleted successfully.')
                        """).update();
    }

    @Test
    void placeholderArgsFormatted() {
        assertThat(messageSource.getMessage("error.ACCOUNT_LOCKED", new Object[] {15}, Locale.ENGLISH))
                .isEqualTo("Your account is temporarily locked. Please try again in 15 minutes.");
    }

    @Test
    void regionalLocaleUsesLanguage() {
        assertThat(messageSource.getMessage("success.default", null, Locale.forLanguageTag("en-US")))
                .isEqualTo("Done.");
    }

    @Test
    void versionChangesAfterUpdate() {
        long before = dbMessageSource.version();
        jdbc.sql(
                        "UPDATE app_messages SET message = 'x', updated_at = now() + interval '1 second' WHERE message_key = 'success.saved' AND locale = 'th'")
                .update();
        dbMessageSource.reload();
        assertThat(dbMessageSource.version()).isGreaterThan(before);
    }
}
