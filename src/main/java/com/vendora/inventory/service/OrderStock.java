package com.vendora.inventory.service;

import com.vendora.catalog.service.MenuCache;
import com.vendora.catalog.service.StockLevels;
import com.vendora.catalog.service.StockLevels.Level;
import com.vendora.catalog.service.StockLevels.State;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.inventory.repository.StockMovementRepository;
import com.vendora.inventory.repository.StockMovementRepository.Taken;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Stock of an order (BR-S3, BR-S4). Products are always taken in id order, so two orders cannot deadlock.
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OrderStock {

    private static final Logger log = LoggerFactory.getLogger(OrderStock.class);

    private final StockLevels levels;
    private final StockMovementRepository movements;
    private final MenuCache menu;
    private final Clock clock;

    public OrderStock(StockLevels levels, StockMovementRepository movements, MenuCache menu, Clock clock) {
        this.levels = levels;
        this.movements = movements;
        this.menu = menu;
        this.clock = clock;
    }

    // All or nothing: the exception rolls back what was already taken. Untracked and deleted products are skipped.
    public void deduct(long companyId, long orderId, long staffId, SortedMap<Long, Integer> quantities) {
        Instant now = clock.instant();
        List<Long> insufficient = new ArrayList<>();
        boolean soldOut = false;
        for (Map.Entry<Long, Integer> e : quantities.entrySet()) {
            long productId = e.getKey();
            int quantity = e.getValue();
            Optional<Level> level = levels.change(companyId, productId, -quantity);
            if (level.isPresent()) {
                int after = level.get().qtyAfter();
                movements.insert(companyId, productId, -quantity, after, "ORDER_ACCEPTED", orderId, null, staffId, now);
                soldOut |= after == 0;
            } else if (levels.state(companyId, productId)
                    .filter(State::trackStock)
                    .isPresent()) {
                insufficient.add(productId);
            }
        }
        if (!insufficient.isEmpty()) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_STOCK, Map.of("productIds", insufficient));
        }
        if (soldOut) {
            menu.invalidateAfterCommit(companyId);
        }
    }

    // Several orders at once when a whole bill is voided.
    public void restore(long companyId, Collection<Long> orderIds, Long staffId) {
        Instant now = clock.instant();
        boolean backInStock = false;
        for (Taken taken : movements.takenByOrders(companyId, orderIds)) {
            long productId = taken.productId();
            long orderId = taken.orderId();
            int quantity = taken.quantity();
            Optional<Level> level = levels.change(companyId, productId, quantity);
            if (level.isEmpty()) {
                // Deleted, no longer tracked, or above the maximum: cancelling must still work.
                log.warn("Stock of product {} not restored for cancelled order {}", productId, orderId);
                continue;
            }
            int after = level.get().qtyAfter();
            movements.insert(companyId, productId, quantity, after, "ORDER_CANCELLED", orderId, null, staffId, now);
            backInStock |= after == quantity;
        }
        if (backInStock) {
            menu.invalidateAfterCommit(companyId);
        }
    }
}
