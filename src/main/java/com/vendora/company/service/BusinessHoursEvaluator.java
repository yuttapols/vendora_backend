package com.vendora.company.service;

import com.vendora.company.entity.BusinessHour;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

public final class BusinessHoursEvaluator {

    private BusinessHoursEvaluator() {}

    // Yesterday counts too: Monday 18:00-02:00 is still open on Tuesday 01:30.
    public static boolean isOpen(List<BusinessHour> hours, ZoneId zone, Instant now) {
        ZonedDateTime local = now.atZone(zone);
        LocalTime time = local.toLocalTime();
        int today = local.getDayOfWeek().getValue();
        int yesterday = local.minusDays(1).getDayOfWeek().getValue();
        return hours.stream().filter(h -> !h.isClosed()).anyMatch(h -> {
            boolean overnight = h.getClose().isBefore(h.getOpen());
            if (h.getDayOfWeek() == today && !time.isBefore(h.getOpen())) {
                return overnight || time.isBefore(h.getClose());
            }
            return overnight && h.getDayOfWeek() == yesterday && time.isBefore(h.getClose());
        });
    }
}
