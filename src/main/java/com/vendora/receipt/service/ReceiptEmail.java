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

    // Asked before the shop's advisory lock and the receipt number are taken, so no lock of the shop is held while
    // the limiter is asked (review I5-S L4). Over a limit the payment still succeeds, only without a mail. Two caps
    // (review I5-S L3): per address within this shop, so another shop cannot use up the guest's quota, then per
    // shop, so a shop cannot mail any number of addresses. The address is checked first: a mail it refuses does not
    // use up the shop's quota. The key holds the SHA-256 of the address, never the address.
    boolean allowed(long companyId, long paymentId, String recipient) {
        if (recipient == null) {
            return false;
        }
        String address = companyId + ":" + TokenHasher.sha256Hex(recipient.toLowerCase(Locale.ROOT));
        if (!rateLimits.tryConsume(RateLimitRule.RECEIPT_EMAIL, address)) {
            log.info("Receipt email of payment {} skipped: the address is over its limit", paymentId);
            return false;
        }
        if (!rateLimits.tryConsume(RateLimitRule.RECEIPT_EMAIL_SHOP, String.valueOf(companyId))) {
            log.info("Receipt email of payment {} skipped: the shop is over its limit", paymentId);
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
        // Design ITER6 §10.2: one line per kind of discount. A receipt with discounts but no lines (issued before
        // Iteration 6, never mailed again) keeps the single "discount" line.
        List<ReceiptSnapshot.Discount> discounts = receipt.discounts() == null ? List.of() : receipt.discounts();
        if (!discounts.isEmpty()) {
            payload.put(
                    "discounts",
                    discounts.stream().map(d -> discount(language, d)).toList());
        } else if (receipt.discountSatang() > 0) {
            payload.put("discount", baht(receipt.discountSatang()));
        }
        if (receipt.pointsEarned() != null && receipt.pointsEarned() > 0) {
            payload.put("pointsEarned", receipt.pointsEarned());
        }
        payload.put("total", baht(receipt.totalSatang()));
        payload.put("method", receipt.payment().method());
        payload.put("link", links.receipt(slug, billToken));
        outbox.enqueue(companyId, EmailTemplate.RECEIPT, recipient, locale, payload);
    }

    // kind picks the text in the template; label is the promotion name only, never the reason of a special discount.
    private static Map<String, Object> discount(Locale language, ReceiptSnapshot.Discount d) {
        Map<String, Object> line = new HashMap<>();
        line.put("kind", d.kind());
        line.put("label", d.label() == null ? null : LocalText.of(language, d.label(), d.labelEn()));
        line.put("points", d.points());
        line.put("amount", baht(d.amountSatang()));
        return line;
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
