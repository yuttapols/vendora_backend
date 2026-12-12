package com.vendora.catalog.service;

import com.vendora.catalog.repository.StockLevelRepository;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// The only way to change products.stock_qty (design §1). Atomic in SQL, never read-modify-write in Java
// (12 §2.3). Runs in the caller's transaction, which must also write the stock movement (BR-S5).
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class StockLevels {

    public static final int MAX_STOCK = 1_000_000;

    public record Level(int qtyAfter, int lowStockThreshold) {}

    // Why change() returned empty. Empty here means the product is missing, deleted or of another shop.
    public record State(boolean trackStock, int stockQty) {}

    private final StockLevelRepository levels;

    public StockLevels(StockLevelRepository levels) {
        this.levels = levels;
    }

    // Empty when the product is not a live tracked product of this shop or the result leaves 0..1,000,000.
    public Optional<Level> change(long companyId, long productId, int delta) {
        return levels.change(companyId, productId, delta, MAX_STOCK);
    }

    public Optional<State> state(long companyId, long productId) {
        return levels.state(companyId, productId);
    }
}
