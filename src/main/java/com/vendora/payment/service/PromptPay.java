package com.vendora.payment.service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

// EMVCo text of a PromptPay QR with a fixed amount (design ITER3 §6.1). Built for each request, never stored or
// logged.
final class PromptPay {

    private static final String AID = "A000000677010111";

    private PromptPay() {}

    // id: a mobile number (10 digits, starts with 0) or a national/tax id (13 digits).
    static String payload(String id, long amountSatang) {
        if (amountSatang <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        String account = switch (id.length()) {
            case 10 -> tag("01", "0066" + id.substring(1));
            case 13 -> tag("02", id);
            default -> throw new IllegalArgumentException("Unknown PromptPay id format");
        };
        String amount = String.format(Locale.ROOT, "%d.%02d", amountSatang / 100, amountSatang % 100);
        String body = tag("00", "01")
                + tag("01", "12")
                + tag("29", tag("00", AID) + account)
                + tag("58", "TH")
                + tag("53", "764")
                + tag("54", amount)
                + "6304";
        return body + String.format(Locale.ROOT, "%04X", crc16(body));
    }

    private static String tag(String id, String value) {
        return id + String.format(Locale.ROOT, "%02d", value.length()) + value;
    }

    // CRC-16/CCITT-FALSE: polynomial 1021, start FFFF.
    private static int crc16(String text) {
        int crc = 0xFFFF;
        for (byte b : text.getBytes(StandardCharsets.US_ASCII)) {
            crc ^= (b & 0xFF) << 8;
            for (int i = 0; i < 8; i++) {
                crc = (crc & 0x8000) == 0 ? crc << 1 : (crc << 1) ^ 0x1021;
            }
            crc &= 0xFFFF;
        }
        return crc;
    }
}
