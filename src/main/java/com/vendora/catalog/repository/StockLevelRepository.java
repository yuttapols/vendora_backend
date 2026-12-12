package com.vendora.catalog.repository;

import com.vendora.catalog.service.StockLevels.Level;
import com.vendora.catalog.service.StockLevels.State;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// schema.md §2.1. The UPDATE locks the row, so concurrent changes queue up and each sees the last result
// (READ COMMITTED). Bumps the version like any other change of the product.
@Repository
public class StockLevelRepository {

    private final JdbcClient jdbc;
    private final Clock clock;

    public StockLevelRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Optional<Level> change(long cid, long productId, int delta, int max) {
        return jdbc.sql("""
                        UPDATE products
                           SET stock_qty = stock_qty + :delta, version = version + 1, updated_at = :now
                         WHERE company_id = :cid AND id = :pid AND track_stock AND deleted_at IS NULL
                           AND stock_qty + :delta BETWEEN 0 AND :max
                        RETURNING stock_qty, low_stock_threshold
                        """)
                .param("delta", delta)
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .param("cid", cid)
                .param("pid", productId)
                .param("max", max)
                .query((rs, n) -> new Level(rs.getInt("stock_qty"), rs.getInt("low_stock_threshold")))
                .optional();
    }

    public Optional<State> state(long cid, long productId) {
        return jdbc.sql("""
                        SELECT track_stock, stock_qty FROM products
                         WHERE company_id = :cid AND id = :pid AND deleted_at IS NULL
                        """)
                .param("cid", cid)
                .param("pid", productId)
                .query((rs, n) -> new State(rs.getBoolean("track_stock"), rs.getInt("stock_qty")))
                .optional();
    }
}
