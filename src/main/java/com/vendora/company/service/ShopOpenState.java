package com.vendora.company.service;

import com.vendora.company.entity.BusinessHour;
import com.vendora.company.entity.Company;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

// BR-C5, shared by the shop page and by ordering so both always agree.
final class ShopOpenState {

    private ShopOpenState() {}

    // null when the shop is open.
    static String closedReason(Company c, List<BusinessHour> week, Instant now) {
        if (c.isTemporarilyClosed()) {
            return "TEMPORARILY_CLOSED";
        }
        return BusinessHoursEvaluator.isOpen(week, ZoneId.of(c.getTimezone()), now) ? null : "OUTSIDE_HOURS";
    }
}
