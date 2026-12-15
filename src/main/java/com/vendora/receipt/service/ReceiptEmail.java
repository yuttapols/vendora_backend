package com.vendora.receipt.service;

import com.vendora.common.i18n.LocalText;
import com.vendora.common.i18n.SupportedLocales;
import com.vendora.common.notification.EmailLinks;
import com.vendora.common.notification.EmailTemplate;
import com.vendora.common.notification.OutboxService;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.security.TokenHasher;
import com.vendora.receipt.model.ReceiptSnapshot;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Receipt mail (design ITER5 §5), only to the address the guest typed at checkout (Type A). Like OrderEmail, anyone
// can type someone else's address, so the mail carries no text written by the customer and no staff name. Sent when
// the receipt is issued only: not on void, not on reprint.
@Component
class ReceiptEmail {

    private static final Logger log = LoggerFactory.getLogger(ReceiptEmail.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm", Locale.ROOT);

    private final OutboxService outbox;
    private final EmailLinks links;
    private final RateLimitService rateLimits;

    ReceiptEmail(OutboxService outbox, EmailLinks links, RateLimitService rateLimits) {
        this.outbox = outbox;
        this.links = links;
        this.rateLimits = rateLimits;
    }

    // Asked before the receipt number is taken, so the counter row is not held while the limiter is asked. Over the
    // limit the payment still succeeds, only without a mail. The key is the SHA-256 of the address.
    boolean allowed(long paymentId, String recipient) {
        if (recipient == null) {
            return false;
        }
        if (!rateLimits.tryConsume(
                RateLimitRule.RECEIPT_EMAIL, TokenHasher.sha256Hex(recipient.toLowerCase(Locale.ROOT)))) {
            log.info("Receipt email of payment {} skipped: the address is over its limit", paymentId);
            return false;
        }
        return true;
    }

    // MANDATORY: the mail is stored with the receipt or not at all.
    @Transactional(propagation = Propagation.MANDATORY)
    void enqueue(
            long companyId,
            String recipient,
            String locale,
            String slug,
            String billToken,
            ZoneId zone,
            ReceiptSnapshot receipt) {
        Locale language = SupportedLocales.fromTag(locale);
        Map<String, Object> payload = new HashMap<>();
        payload.put(
                "shopName",
                LocalText.of(language, receipt.shop().name(), receipt.shop().nameEn()));
        payload.put("receiptNo", receipt.receiptNo());
        payload.put("paidAt", TIME.format(receipt.payment().paidAt().atZone(zone)));
        payload.put(
                "lines", receipt.lines().stream().map(l -> line(language, l)).toList());
        if (receipt.discountSatang() > 0) {
            payload.put("discount", baht(receipt.discountSatang()));
        }
        payload.put("total", baht(receipt.totalSatang()));
        payload.put("method", receipt.payment().method());
        payload.put("link", links.receipt(slug, billToken));
        outbox.enqueue(companyId, EmailTemplate.RECEIPT, recipient, locale, payload);
    }

    private static Map<String, Object> line(Locale language, ReceiptSnapshot.Line l) {
        List<String> options = l.options().stream()
                .map(o -> LocalText.of(language, o.name(), o.nameEn()))
                .toList();
        return Map.of(
                "name", LocalText.of(language, l.name(), l.nameEn()),
                "quantity", l.quantity(),
                "options", String.join(", ", options),
                "total", baht(l.lineTotalSatang()));
    }

    private static String baht(long satang) {
        return String.format(Locale.ROOT, "%,d.%02d", satang / 100, satang % 100);
    }
}
