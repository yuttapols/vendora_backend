package com.vendora.ordering.service;

import com.vendora.common.i18n.LocalText;
import com.vendora.common.i18n.SupportedLocales;
import com.vendora.common.notification.EmailLinks;
import com.vendora.common.notification.EmailTemplate;
import com.vendora.common.notification.OutboxService;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.security.TokenHasher;
import com.vendora.company.service.OrderingShop;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.model.PricedOrder;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Receipt of a new order (3.6). Anyone can type someone else's address, so the mail never carries text written by
// the customer (name, notes): it would be a way to send messages from our domain.
@Component
class OrderEmail {

    private static final Logger log = LoggerFactory.getLogger(OrderEmail.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm", Locale.ROOT);

    private final OutboxService outbox;
    private final EmailLinks links;
    private final RateLimitService rateLimits;

    OrderEmail(OutboxService outbox, EmailLinks links, RateLimitService rateLimits) {
        this.outbox = outbox;
        this.links = links;
        this.rateLimits = rateLimits;
    }

    // Over the limit the order still succeeds, only without a mail.
    @Transactional(propagation = Propagation.MANDATORY)
    void enqueue(OrderingShop shop, Order order, PricedOrder priced) {
        String recipient = order.getGuestEmail();
        if (recipient == null) {
            return;
        }
        if (!rateLimits.tryConsume(
                RateLimitRule.ORDER_EMAIL, TokenHasher.sha256Hex(recipient.toLowerCase(Locale.ROOT)))) {
            log.info("Email of order {} skipped: the address is over its limit", order.getId());
            return;
        }
        Locale locale = SupportedLocales.fromTag(order.getLocale());
        List<Map<String, Object>> lines =
                priced.lines().stream().map(l -> line(locale, l)).toList();
        outbox.enqueue(
                shop.companyId(),
                EmailTemplate.ORDER_PLACED,
                recipient,
                order.getLocale(),
                Map.of(
                        "shopName", LocalText.of(locale, shop.name(), shop.nameEn()),
                        "queueNo", order.getQueueNo(),
                        "placedAt", TIME.format(order.getPlacedAt().atZone(shop.zone())),
                        "lines", lines,
                        "total", baht(priced.subtotalSatang()),
                        "link", links.order(shop.slug(), order.getPublicToken())));
    }

    private static Map<String, Object> line(Locale locale, PricedOrder.Line l) {
        List<String> options = l.options().stream()
                .map(o -> LocalText.of(locale, o.name(), o.nameEn()))
                .toList();
        return Map.of(
                "name", LocalText.of(locale, l.name(), l.nameEn()),
                "quantity", l.quantity(),
                "options", String.join(", ", options),
                "total", baht(l.lineTotalSatang()));
    }

    private static String baht(long satang) {
        return String.format(Locale.ROOT, "%,d.%02d", satang / 100, satang % 100);
    }
}
