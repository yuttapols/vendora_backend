package com.vendora.company;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.company.entity.BusinessHour;
import com.vendora.company.service.BusinessHoursEvaluator;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

// 2026-12-14 is a Monday; Bangkok is UTC+7.
class BusinessHoursEvaluatorTest {

    static final ZoneId BKK = ZoneId.of("Asia/Bangkok");

    @Test
    void BR_C5_openWithinSameDayHours() {
        var hours = List.of(open(1, "10:00", "20:00"));
        assertThat(isOpen(hours, "2026-12-14T05:00:00Z")).isTrue();
        assertThat(isOpen(hours, "2026-12-14T03:00:00Z")).as("opening minute").isTrue();
        assertThat(isOpen(hours, "2026-12-14T02:59:59Z")).isFalse();
        assertThat(isOpen(hours, "2026-12-14T13:00:00Z")).as("closing minute").isFalse();
    }

    @Test
    void overnight_openAfterMidnightUsesPreviousDay() {
        var hours = List.of(open(1, "18:00", "02:00"), closed(2));
        assertThat(isOpen(hours, "2026-12-14T12:00:00Z")).isTrue();
        assertThat(isOpen(hours, "2026-12-14T18:30:00Z")).as("Tue 01:30").isTrue();
        assertThat(isOpen(hours, "2026-12-14T19:30:00Z")).as("Tue 02:30").isFalse();
        assertThat(isOpen(hours, "2026-12-13T18:30:00Z")).as("Mon 01:30").isFalse();
    }

    @Test
    void overnight_sundayIntoMonday() {
        assertThat(isOpen(List.of(open(7, "18:00", "02:00")), "2026-12-13T18:30:00Z"))
                .isTrue();
    }

    @Test
    void closingAtMidnight_isOpenUntilMidnightOnly() {
        var hours = List.of(open(1, "10:00", "00:00"), closed(2));
        assertThat(isOpen(hours, "2026-12-14T16:59:00Z")).isTrue();
        assertThat(isOpen(hours, "2026-12-14T17:00:00Z")).isFalse();
    }

    @Test
    void usesShopTimezoneNotServerTimezone() {
        var hours = List.of(closed(1), open(2, "00:00", "01:00"));
        assertThat(isOpen(hours, "2026-12-14T17:30:00Z"))
                .as("Tue 00:30 in Bangkok")
                .isTrue();
    }

    @Test
    void closedDay_isClosed() {
        assertThat(isOpen(List.of(closed(1)), "2026-12-14T05:00:00Z")).isFalse();
        assertThat(isOpen(List.of(), "2026-12-14T05:00:00Z")).isFalse();
    }

    private static boolean isOpen(List<BusinessHour> hours, String now) {
        return BusinessHoursEvaluator.isOpen(hours, BKK, Instant.parse(now));
    }

    private static BusinessHour open(int day, String from, String to) {
        return new BusinessHour(1, day, false, LocalTime.parse(from), LocalTime.parse(to));
    }

    private static BusinessHour closed(int day) {
        return new BusinessHour(1, day, true, LocalTime.parse("00:00"), LocalTime.parse("23:59"));
    }
}
