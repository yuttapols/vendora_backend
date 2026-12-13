package com.vendora.common.csv;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

// CSV for Excel (design ITER4 §6, BR-RP5): UTF-8 with a BOM so Thai opens correctly, CRLF line ends, RFC 4180
// quoting. Text that a user typed goes through text(), which defuses formula injection; numbers, dates and money
// that the server made go through the other writers as they are.
public final class CsvWriter implements AutoCloseable {

    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final Writer out;
    private boolean rowStarted;

    private CsvWriter(Writer out) {
        this.out = out;
    }

    // Writes the BOM at once. Closing the writer flushes it but leaves the stream open for the caller.
    public static CsvWriter open(OutputStream stream) {
        try {
            stream.write(BOM);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new CsvWriter(new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8), 16 * 1024));
    }

    // A value a user entered (product name, SKU). Null is an empty cell.
    public CsvWriter text(String value) {
        return cell(value == null ? "" : defuse(value));
    }

    public CsvWriter number(long value) {
        return cell(Long.toString(value));
    }

    // Satang as baht with exactly two decimals, integer arithmetic only: 123450 -> 1234.50
    public CsvWriter money(long satang) {
        return cell(baht(satang));
    }

    // A value the server made (period label, ISO date, TRUE/FALSE). Still quoted if it needs to be.
    public CsvWriter plain(String value) {
        return cell(value == null ? "" : value);
    }

    public CsvWriter endRow() {
        write("\r\n");
        rowStarted = false;
        return this;
    }

    public void flush() {
        try {
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        flush();
    }

    static String baht(long satang) {
        long abs = Math.abs(satang);
        long fraction = abs % 100;
        return (satang < 0 ? "-" : "") + (abs / 100) + "." + (fraction < 10 ? "0" : "") + fraction;
    }

    // A cell that starts with one of these is run as a formula by Excel and LibreOffice; a leading ' makes it text.
    static String defuse(String value) {
        if (!value.isEmpty()) {
            char first = value.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                return "'" + value;
            }
        }
        return value;
    }

    static String quote(String value) {
        boolean needs = false;
        for (int i = 0; i < value.length() && !needs; i++) {
            char c = value.charAt(i);
            needs = c == ',' || c == '"' || c == '\r' || c == '\n';
        }
        return needs ? "\"" + value.replace("\"", "\"\"") + "\"" : value;
    }

    private CsvWriter cell(String value) {
        if (rowStarted) {
            write(",");
        }
        write(quote(value));
        rowStarted = true;
        return this;
    }

    private void write(String s) {
        try {
            out.write(s);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
