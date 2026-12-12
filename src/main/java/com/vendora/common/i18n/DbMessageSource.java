package com.vendora.common.i18n;

import java.text.MessageFormat;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.context.support.AbstractMessageSource;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Messages come from table app_messages; messages_*.properties is only a fallback.
@Component("messageSource")
public class DbMessageSource extends AbstractMessageSource {

    static final String VERSION_KEY = "msg:version";
    private static final Logger log = LoggerFactory.getLogger(DbMessageSource.class);
    private static final Set<String> PUBLIC_CATEGORIES = Set.of("ERROR", "VALIDATION", "WARNING", "SUCCESS", "INFO");

    private record Entry(String category, String message) {}

    private record Catalog(long version, Map<String, Map<String, Entry>> byLocale) {
        static final Catalog EMPTY = new Catalog(0, Map.of());
    }

    private final AppMessageRepository repository;
    private final StringRedisTemplate redis;
    private volatile Catalog catalog = Catalog.EMPTY;

    public DbMessageSource(AppMessageRepository repository, StringRedisTemplate redis) {
        this.repository = repository;
        this.redis = redis;
        ResourceBundleMessageSource fallback = new ResourceBundleMessageSource();
        fallback.setBasename("messages");
        fallback.setDefaultEncoding("UTF-8");
        fallback.setFallbackToSystemLocale(false);
        fallback.setDefaultLocale(SupportedLocales.DEFAULT);
        setParentMessageSource(fallback);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void loadOnStartup() {
        reload();
    }

    public synchronized void reload() {
        try {
            Map<String, Map<String, Entry>> byLocale = new HashMap<>();
            long version = 0;
            for (AppMessageRepository.Row row : repository.findAll()) {
                byLocale.computeIfAbsent(row.locale(), l -> new HashMap<>())
                        .put(row.key(), new Entry(row.category(), row.message()));
                version = Math.max(version, row.updatedAt().toEpochMilli());
            }
            catalog = new Catalog(version, byLocale);
            log.info("Loaded {} message locales, version {}", byLocale.size(), Instant.ofEpochMilli(version));
        } catch (RuntimeException e) {
            log.error("Cannot load app_messages, keeping previous catalog and properties fallback", e);
        }
    }

    public void publishChange() {
        reload();
        try {
            redis.opsForValue().set(VERSION_KEY, Long.toString(catalog.version()));
        } catch (RuntimeException e) {
            log.warn("Cannot publish message version to Redis; other instances refresh on restart", e);
        }
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT30S")
    public void syncWithOtherInstances() {
        try {
            String remote = redis.opsForValue().get(VERSION_KEY);
            if (remote != null && Long.parseLong(remote) > catalog.version()) {
                reload();
            }
        } catch (RuntimeException e) {
            log.warn("Message version check failed: {}", e.getMessage());
        }
    }

    public long version() {
        return catalog.version();
    }

    public Map<String, String> publicMessages(Locale locale) {
        Map<String, Entry> entries = catalog.byLocale().getOrDefault(lang(locale), Map.of());
        Map<String, String> result = new HashMap<>();
        entries.forEach((key, entry) -> {
            if (PUBLIC_CATEGORIES.contains(entry.category())) {
                result.put(key, entry.message());
            }
        });
        return result;
    }

    @Override
    protected String resolveCodeWithoutArguments(String code, Locale locale) {
        Entry entry = catalog.byLocale().getOrDefault(lang(locale), Map.of()).get(code);
        return entry == null ? null : entry.message();
    }

    @Override
    protected MessageFormat resolveCode(String code, Locale locale) {
        String message = resolveCodeWithoutArguments(code, locale);
        return message == null ? null : createMessageFormat(message, SupportedLocales.normalize(locale));
    }

    private static String lang(Locale locale) {
        return SupportedLocales.normalize(locale).getLanguage();
    }
}
