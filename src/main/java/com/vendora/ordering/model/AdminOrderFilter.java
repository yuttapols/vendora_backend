package com.vendora.ordering.model;

import com.vendora.common.search.HistoryQuery;
import java.util.List;

// Filters of the back office order list (design ITER4 §7). Empty lists, null search and an open range mean "no
// filter", which is what the order board sends.
public record AdminOrderFilter(
        List<String> statuses,
        String channel,
        List<String> paymentStatuses,
        HistoryQuery.Range range,
        HistoryQuery.Search search) {

    public AdminOrderFilter {
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
        paymentStatuses = paymentStatuses == null ? List.of() : List.copyOf(paymentStatuses);
        range = range == null ? new HistoryQuery.Range(null, null) : range;
    }
}
