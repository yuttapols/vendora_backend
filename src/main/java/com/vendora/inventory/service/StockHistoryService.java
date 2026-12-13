package com.vendora.inventory.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.inventory.dto.MovementFilter;
import com.vendora.inventory.dto.StockMovementDto;
import com.vendora.inventory.repository.StockMovementRepository;
import com.vendora.inventory.repository.StockMovementRepository.Cursor;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Stock history with keyset paging on (created_at, id), newest first. from/to are days in the shop's timezone.
@Service
@Transactional(readOnly = true)
public class StockHistoryService {

    // Microseconds since the epoch, then the id. Postgres keeps microseconds; rounding would skip or repeat rows.
    private static final Pattern CURSOR = Pattern.compile("(-?\\d{1,19}):(\\d{1,19})");
    // Days and cursor times outside this range cannot hold stock history; java.time or timestamptz would fail on them.
    static final LocalDate FIRST_DAY = LocalDate.of(2000, 1, 1);
    static final LocalDate LAST_DAY = LocalDate.of(2100, 12, 31);
    private static final Instant EARLIEST =
            FIRST_DAY.atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
    private static final Instant LATEST =
            LAST_DAY.plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant();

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
        Cursor after = cursor == null ? null : decode(cursor);
        if (productId != null && !movements.productExists(companyId, productId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        ZoneId zone = shops.timezone(companyId);
        MovementFilter filter = new MovementFilter(
                productId,
                reason,
                from == null ? null : from.atStartOfDay(zone).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant());
        List<StockMovementDto> rows = movements.page(companyId, filter, after, size);
        if (rows.size() <= size) {
            return new CursorResponse<>(rows, null);
        }
        StockMovementDto last = rows.get(size - 1);
        return new CursorResponse<>(rows.subList(0, size), encode(last.createdAt(), last.id()));
    }

    static String encode(Instant at, long id) {
        long micros = Math.addExact(Math.multiplyExact(at.getEpochSecond(), 1_000_000L), at.getNano() / 1_000);
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString((micros + ":" + id).getBytes(StandardCharsets.US_ASCII));
    }

    static Cursor decode(String cursor) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
            Matcher m = CURSOR.matcher(raw);
            if (!m.matches()) {
                throw invalid("cursor", "Invalid", "validation.cursor");
            }
            long micros = Long.parseLong(m.group(1));
            Instant at =
                    Instant.ofEpochSecond(Math.floorDiv(micros, 1_000_000L), Math.floorMod(micros, 1_000_000L) * 1_000);
            if (at.isBefore(EARLIEST) || !at.isBefore(LATEST)) {
                throw invalid("cursor", "Invalid", "validation.cursor");
            }
            return new Cursor(at, Long.parseLong(m.group(2)));
        } catch (IllegalArgumentException | java.time.DateTimeException e) {
            throw invalid("cursor", "Invalid", "validation.cursor");
        }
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
