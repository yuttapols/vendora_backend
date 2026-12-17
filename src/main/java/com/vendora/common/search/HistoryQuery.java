package com.vendora.common.search;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.web.Text;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

// Shared rules of the order and payment history (design ITER4 §7): the day range in the shop's timezone and the
// search box. The SQL fragment it builds uses named parameters prefixed "hq", so callers must not use that prefix.
public final class HistoryQuery {

    public static final int MAX_DAYS = 366;
    // Searching without a range looks at the last 30 days only, so a search never scans the whole history.
    public static final int DEFAULT_SEARCH_DAYS = 30;
    public static final int MAX_QUERY_LENGTH = 40;

    // Days outside this range cannot hold history; java.time or timestamptz would fail on them.
    private static final LocalDate FIRST_DAY = LocalDate.of(2000, 1, 1);
    private static final LocalDate LAST_DAY = LocalDate.of(2100, 12, 31);

    private static final Pattern QUEUE_NO = Pattern.compile("[A-Z]{0,3}[0-9]{1,4}");
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    private static final Pattern PHONE = Pattern.compile("[0-9]{3,10}");
    // What an employee may type to find a phone they cannot see in full: the last 4 digits (shown to them) or the
    // whole number. Anything in between would let them guess the hidden digits one at a time (ITER4 review M1).
    private static final Pattern LAST_FOUR = Pattern.compile("[0-9]{4}");
    private static final Pattern WHOLE_PHONE = Pattern.compile("[0-9]{9,10}");

    // [from, to) in UTC. Both null: no time filter (the list works as before).
    public record Range(Instant from, Instant to) {

        public boolean isOpen() {
            return from == null && to == null;
        }
    }

    // One search box value, already stripped. Use condition() to put it into SQL. fullPhones is false for an
    // employee, who sees phones masked: then a phone matches only on its last 4 digits or as a whole.
    public record Search(String text, boolean fullPhones) {

        // Columns are SQL expressions of the caller, e.g. "o.queue_no". tableNameColumn may be null.
        public String condition(
                String queueNoColumn,
                String phoneColumn,
                String nameColumn,
                String tableNameColumn,
                Map<String, Object> params) {
            List<String> or = new ArrayList<>();
            String upper = text.toUpperCase(Locale.ROOT);
            if (QUEUE_NO.matcher(upper).matches()) {
                if (DIGITS.matcher(upper).matches()) {
                    // Digits only: compare with the number part, so "12" finds A012 and B12.
                    or.add("ltrim(regexp_replace(" + queueNoColumn + ", '[^0-9]', '', 'g'), '0') = :hqQueueDigits");
                    params.put("hqQueueDigits", upper.replaceFirst("^0+", ""));
                } else {
                    // Only A-Z and 0-9 here, so nothing to escape.
                    or.add(queueNoColumn + " LIKE :hqQueuePrefix");
                    params.put("hqQueuePrefix", upper + "%");
                }
            }
            if (fullPhones && PHONE.matcher(text).matches()) {
                or.add(phoneColumn + " LIKE :hqPhone");
                params.put("hqPhone", "%" + text + "%");
            } else if (!fullPhones && LAST_FOUR.matcher(text).matches()) {
                or.add("right(" + phoneColumn + ", 4) = :hqPhone");
                params.put("hqPhone", text);
            } else if (!fullPhones && WHOLE_PHONE.matcher(text).matches()) {
                or.add(phoneColumn + " = :hqPhone");
                params.put("hqPhone", text);
            }
            or.add(nameColumn + " ILIKE :hqName ESCAPE '\\'");
            if (tableNameColumn != null) {
                or.add(tableNameColumn + " ILIKE :hqName ESCAPE '\\'");
            }
            params.put("hqName", Text.likeContains(text));
            return "(" + String.join(" OR ", or) + ")";
        }

        // The member list (design ITER6 §6.1): the name always; the phone by the same rules as above; the email when
        // the text has an @, any part of it for the shop admin, the whole address only (citext =) for an employee,
        // who sees it masked. emailColumn must be citext.
        public String memberCondition(
                String phoneColumn, String nameColumn, String emailColumn, Map<String, Object> params) {
            List<String> or = new ArrayList<>();
            if (text.indexOf('@') >= 0) {
                if (fullPhones) {
                    or.add(emailColumn + " ILIKE :hqEmail ESCAPE '\\'");
                    params.put("hqEmail", Text.likeContains(text));
                } else {
                    or.add(emailColumn + " = CAST(:hqEmail AS citext)");
                    params.put("hqEmail", text);
                }
            } else if (fullPhones && PHONE.matcher(text).matches()) {
                or.add(phoneColumn + " LIKE :hqPhone");
                params.put("hqPhone", "%" + text + "%");
            } else if (!fullPhones && LAST_FOUR.matcher(text).matches()) {
                or.add("right(" + phoneColumn + ", 4) = :hqPhone");
                params.put("hqPhone", text);
            } else if (!fullPhones && WHOLE_PHONE.matcher(text).matches()) {
                or.add(phoneColumn + " = :hqPhone");
                params.put("hqPhone", text);
            }
            or.add(nameColumn + " ILIKE :hqName ESCAPE '\\'");
            params.put("hqName", Text.likeContains(text));
            return "(" + String.join(" OR ", or) + ")";
        }
    }

    private HistoryQuery() {}

    // null when there is nothing to search. Longer than 40 characters is a validation error. fullPhones: the
    // caller sees phone numbers in full (the shop admin).
    public static Search search(String q, boolean fullPhones) {
        String text = Text.trimToNull(q);
        if (text == null) {
            return null;
        }
        if (text.length() > MAX_QUERY_LENGTH || !text.matches(Text.NO_CONTROL)) {
            throw invalid("q", "Size", "validation.maxLength");
        }
        return new Search(text, fullPhones);
    }

    // from/to are days in the shop's timezone, both ends included. A missing end: to = today, from = 30 days
    // before to. Both missing: no range, unless the caller searches.
    public static Range range(LocalDate from, LocalDate to, boolean searching, ZoneId zone, Clock clock) {
        requireInRange("from", from);
        requireInRange("to", to);
        if (from == null && to == null && !searching) {
            return new Range(null, null);
        }
        LocalDate end = to != null ? to : LocalDate.now(clock.withZone(zone));
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_SEARCH_DAYS - 1);
        if (start.isAfter(end)) {
            throw invalid("from", "DateRange", "validation.dateRange");
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_DAYS) {
            throw new BusinessException(ErrorCode.REPORT_RANGE_TOO_LARGE, Map.of("max", MAX_DAYS, "unit", "DAY"));
        }
        return new Range(
                start.atStartOfDay(zone).toInstant(),
                end.plusDays(1).atStartOfDay(zone).toInstant());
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
