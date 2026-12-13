package com.vendora.common.response;

import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Keyset cursor for lists ordered by (time, id), newest first. Text form: base64url("{micros}:{id}").
public record TimeCursor(Instant at, long id) {

    // Postgres keeps microseconds; rounding would skip or repeat rows.
    private static final Pattern FORMAT = Pattern.compile("(-?\\d{1,19}):(\\d{1,19})");
    // Times outside this range cannot be in our data; timestamptz would fail on them.
    private static final Instant EARLIEST = Instant.parse("2000-01-01T00:00:00Z");
    private static final Instant LATEST = Instant.parse("2101-01-01T00:00:00Z");

    public String encode() {
        long micros = Math.addExact(Math.multiplyExact(at.getEpochSecond(), 1_000_000L), at.getNano() / 1_000);
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString((micros + ":" + id).getBytes(StandardCharsets.US_ASCII));
    }

    // null stays null: the first page has no cursor.
    public static TimeCursor decode(String cursor) {
        if (cursor == null) {
            return null;
        }
        try {
            Matcher m = FORMAT.matcher(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII));
            if (!m.matches()) {
                throw invalid();
            }
            long micros = Long.parseLong(m.group(1));
            Instant at =
                    Instant.ofEpochSecond(Math.floorDiv(micros, 1_000_000L), Math.floorMod(micros, 1_000_000L) * 1_000);
            if (at.isBefore(EARLIEST) || !at.isBefore(LATEST)) {
                throw invalid();
            }
            return new TimeCursor(at, Long.parseLong(m.group(2)));
        } catch (IllegalArgumentException | DateTimeException e) {
            throw invalid();
        }
    }

    // rows holds one more than size when a next page exists.
    public static <T> CursorResponse<T> page(List<T> rows, int size, Function<T, TimeCursor> position) {
        if (rows.size() <= size) {
            return new CursorResponse<>(rows, null);
        }
        return new CursorResponse<>(
                List.copyOf(rows.subList(0, size)),
                position.apply(rows.get(size - 1)).encode());
    }

    private static InvalidFieldsException invalid() {
        return new InvalidFieldsException(List.of(new InvalidField("cursor", "Invalid", "validation.cursor")));
    }
}
