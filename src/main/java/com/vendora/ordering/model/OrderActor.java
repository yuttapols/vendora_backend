package com.vendora.ordering.model;

import java.util.UUID;

// Who is calling a storefront endpoint. A member still carries the guest id of the device, because orders placed
// before signing in belong to that device. Both null: an unknown caller who owns nothing.
public record OrderActor(Long customerId, UUID guestId) {

    public boolean isCustomer() {
        return customerId != null;
    }

    // Orders of a member never store the guest id, so the next person on a shared device cannot see them.
    public UUID guestIdToStore() {
        return isCustomer() ? null : guestId;
    }

    // An order of a member belongs to that member only; the cookie is not enough (design ITER3 §2.3).
    public boolean owns(Long orderCustomerId, UUID orderGuestId) {
        return orderCustomerId != null
                ? orderCustomerId.equals(customerId)
                : orderGuestId != null && orderGuestId.equals(guestId);
    }

    // "GUEST" or "CUSTOMER", as in payments.created_by_type.
    public String type() {
        return isCustomer() ? "CUSTOMER" : "GUEST";
    }

    public String rateLimitKey(long companyId) {
        return companyId + (isCustomer() ? ":customer:" + customerId : ":guest:" + guestId);
    }
}
