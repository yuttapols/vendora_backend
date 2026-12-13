package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.TokenHasher;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.repository.OrderQueries;
import com.vendora.ordering.repository.OrderRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

// design ITER3 §5: the key lives with the order in Postgres, so a retry is safe even while Redis is down.
@Component
class OrderIdempotency {

    private final OrderQueries queries;
    private final OrderRepository orders;
    private final JsonMapper json;

    OrderIdempotency(OrderQueries queries, OrderRepository orders, JsonMapper json) {
        this.queries = queries;
        this.orders = orders;
        this.json = json;
    }

    // scope separates queue orders from orders of each table.
    Order.Idempotency of(UUID key, String scope, Object request) {
        return new Order.Idempotency(key, TokenHasher.sha256Hex(scope + ":" + json.writeValueAsString(request)));
    }

    // Holds the key until the caller's transaction ends, so a second click waits and then finds the order.
    Optional<Order> findEarlier(long companyId, Order.Idempotency request) {
        queries.lockIdempotencyKey(companyId, request.key());
        Optional<Order> earlier = orders.findByIdempotencyKey(request.key());
        if (earlier.filter(o -> !request.requestHash().equals(o.getRequestHash()))
                .isPresent()) {
            throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
        return earlier;
    }
}
