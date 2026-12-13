package com.vendora.report.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.report.model.Granularity;
import com.vendora.report.model.ReportRange;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

// Checks and widens report ranges (design ITER4 §5.2): from/to are days in the shop's timezone, both included.
@Component
public class ReportRanges {

    // Days outside this range hold no sales; java.time or timestamptz would also fail on extreme values.
    static final LocalDate FIRST_DAY = LocalDate.of(2000, 1, 1);
    static final LocalDate LAST_DAY = LocalDate.of(2100, 12, 31);

    // Top products and the rebuild work on plain days (design §5.3 R4, R7).
    public static final int MAX_DAYS = 366;

    private final ShopDirectory shops;

    public ReportRanges(ShopDirectory shops) {
        this.shops = shops;
    }

    public ReportRange buckets(long companyId, Granularity granularity, LocalDate from, LocalDate to) {
        requireOrder(from, to);
        LocalDate start = granularity.start(from);
        long count = granularity.unit().between(start, granularity.start(to)) + 1;
        if (count > granularity.max()) {
            throw tooLong(granularity.max(), granularity.name());
        }
        return new ReportRange(granularity, start, granularity.end(to), shops.timezone(companyId));
    }

    // A plain day range of at most MAX_DAYS days.
    public ReportRange days(long companyId, LocalDate from, LocalDate to) {
        requireDays(from, to);
        return new ReportRange(Granularity.DAY, from, to, shops.timezone(companyId));
    }

    public static void requireDays(LocalDate from, LocalDate to) {
        requireOrder(from, to);
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw tooLong(MAX_DAYS, Granularity.DAY.name());
        }
    }

    public ZoneId zone(long companyId) {
        return shops.timezone(companyId);
    }

    private static void requireOrder(LocalDate from, LocalDate to) {
        if (from == null) {
            throw new InvalidFieldsException(List.of(InvalidField.required("from")));
        }
        if (to == null) {
            throw new InvalidFieldsException(List.of(InvalidField.required("to")));
        }
        if (from.isBefore(FIRST_DAY) || from.isAfter(LAST_DAY)) {
            throw dateRange("from");
        }
        if (to.isBefore(FIRST_DAY) || to.isAfter(LAST_DAY)) {
            throw dateRange("to");
        }
        if (from.isAfter(to)) {
            throw dateRange("from");
        }
    }

    private static InvalidFieldsException dateRange(String field) {
        return new InvalidFieldsException(List.of(new InvalidField(field, "DateRange", "validation.dateRange")));
    }

    private static BusinessException tooLong(int max, String unit) {
        return new BusinessException(ErrorCode.REPORT_RANGE_TOO_LARGE, Map.of("max", max, "unit", unit));
    }
}
