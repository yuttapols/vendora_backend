package com.vendora.report.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

// A request range widened to whole buckets: from is the first day of the first bucket, to the last day of the last.
// fromTs/toTs are [from 00:00, to+1 00:00) in the shop's timezone.
public record ReportRange(Granularity granularity, LocalDate from, LocalDate to, ZoneId zone) {

    public Instant fromTs() {
        return from.atStartOfDay(zone).toInstant();
    }

    public Instant toTs() {
        return to.plusDays(1).atStartOfDay(zone).toInstant();
    }

    // First day of every bucket, oldest first.
    public List<LocalDate> buckets() {
        List<LocalDate> result = new ArrayList<>();
        for (LocalDate b = from; !b.isAfter(to); b = b.plus(1, granularity.unit())) {
            result.add(b);
        }
        return result;
    }

    public LocalDate lastBucket() {
        return granularity.start(to);
    }

    public String label(LocalDate bucketStart) {
        return granularity.label(bucketStart);
    }
}
