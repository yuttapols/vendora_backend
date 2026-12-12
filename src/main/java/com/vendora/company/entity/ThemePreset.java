package com.vendora.company.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Locale;

// Stored lowercase in DB (CHECK constraint uses 'vendora', 'sunset', ...).
public enum ThemePreset {
    VENDORA,
    SUNSET,
    OCEAN,
    BERRY,
    FOREST,
    PLUM,
    CHARCOAL;

    public String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static ThemePreset fromDb(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }

    @Converter
    public static class JpaConverter implements AttributeConverter<ThemePreset, String> {

        @Override
        public String convertToDatabaseColumn(ThemePreset preset) {
            return preset == null ? null : preset.dbValue();
        }

        @Override
        public ThemePreset convertToEntityAttribute(String value) {
            return value == null ? null : fromDb(value);
        }
    }
}
