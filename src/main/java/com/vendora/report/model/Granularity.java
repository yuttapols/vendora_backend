package com.vendora.report.model;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

// Bucket size of a report (design ITER4 §5.2). max is the most buckets one request may ask for.
public enum Granularity {
    DAY(92, ChronoUnit.DAYS, "day", "1 day"),
    MONTH(36, ChronoUnit.MONTHS, "month", "1 month"),
    YEAR(10, ChronoUnit.YEARS, "year", "1 year");

    private final int max;
    private final ChronoUnit unit;
    private final String sqlField;
    private final String sqlStep;

    Granularity(int max, ChronoUnit unit, String sqlField, String sqlStep) {
        this.max = max;
        this.unit = unit;
        this.sqlField = sqlField;
        this.sqlStep = sqlStep;
    }

    public int max() {
        return max;
    }

    public ChronoUnit unit() {
        return unit;
    }

    // Bound as a parameter of date_trunc(), never spliced into SQL.
    public String sqlField() {
        return sqlField;
    }

    // Bound as CAST(:step AS interval) for generate_series().
    public String sqlStep() {
        return sqlStep;
    }

    public LocalDate start(LocalDate day) {
        return switch (this) {
            case DAY -> day;
            case MONTH -> day.withDayOfMonth(1);
            case YEAR -> day.withDayOfYear(1);
        };
    }

    public LocalDate end(LocalDate day) {
        return start(day).plus(1, unit).minusDays(1);
    }

    // 2026-12-01, 2026-12 or 2026
    public String label(LocalDate bucketStart) {
        return switch (this) {
            case DAY -> bucketStart.toString();
            case MONTH -> bucketStart.toString().substring(0, 7);
            case YEAR -> Integer.toString(bucketStart.getYear());
        };
    }
}
