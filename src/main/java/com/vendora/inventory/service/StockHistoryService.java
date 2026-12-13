package com.vendora.inventory.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.TimeCursor;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.inventory.dto.MovementFilter;
import com.vendora.inventory.dto.StockMovementDto;
import com.vendora.inventory.repository.StockMovementRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Stock history with keyset paging on (created_at, id), newest first. from/to are days in the shop's timezone.
@Service
@Transactional(readOnly = true)
public class StockHistoryService {

    // Days outside this range cannot hold stock history; java.time or timestamptz would fail on them.
    static final LocalDate FIRST_DAY = LocalDate.of(2000, 1, 1);
    static final LocalDate LAST_DAY = LocalDate.of(2100, 12, 31);

    private final StockMovementRepository movements;
    private final ShopDirectory shops;

    public StockHistoryService(StockMovementRepository movements, ShopDirectory shops) {
        this.movements = movements;
        this.shops = shops;
    }

    public CursorResponse<StockMovementDto> page(
            long companyId, Long productId, String reason, LocalDate from, LocalDate to, String cursor, int size) {
        requireInRange("from", from);
        requireInRange("to", to);
        if (from != null && to != null && from.isAfter(to)) {
            throw invalid("from", "DateRange", "validation.dateRange");
        }
        TimeCursor after = TimeCursor.decode(cursor);
        if (productId != null && !movements.productExists(companyId, productId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        ZoneId zone = shops.timezone(companyId);
        MovementFilter filter = new MovementFilter(
                productId,
                reason,
                from == null ? null : from.atStartOfDay(zone).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant());
        return TimeCursor.page(
                movements.page(companyId, filter, after, size),
                size,
                last -> new TimeCursor(last.createdAt(), last.id()));
    }

    private static void requireInRange(String field, LocalDate day) {
        if (day != null && (day.isBefore(FIRST_DAY) || day.isAfter(LAST_DAY))) {
            throw invalid(field, "DateRange", "validation.dateRange");
        }
    }

    private static InvalidFieldsException invalid(String field, String code, String key) {
        return new InvalidFieldsException(List.of(new InvalidField(field, code, key)));
    }
}
