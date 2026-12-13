package com.vendora.ordering.web;

import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.GuestCookieService;
import com.vendora.ordering.model.OrderActor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Objects;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

// The only place that turns a storefront request into an owner. A staff token or a member of another shop counts
// as a guest: its id means something else here (design ITER3 §2.2).
@Component
public class OrderActorResolver {

    private final GuestCookieService guests;

    public OrderActorResolver(GuestCookieService guests) {
        this.guests = guests;
    }

    // For requests that create something: a guest without a cookie gets one.
    public OrderActor resolve(HttpServletRequest request, HttpServletResponse response) {
        Long customerId = customerOfThisShop();
        return new OrderActor(
                customerId,
                customerId == null
                        ? guests.ensure(request, response)
                        : guests.read(request).orElse(null));
    }

    // For reads and cancel: never sets a cookie.
    public OrderActor peek(HttpServletRequest request) {
        return new OrderActor(customerOfThisShop(), guests.read(request).orElse(null));
    }

    private static Long customerOfThisShop() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null
                        && auth.getPrincipal() instanceof CurrentPrincipal p
                        && p.type() == PrincipalType.CUSTOMER
                        && Objects.equals(p.companyId(), TenantContext.require())
                ? p.id()
                : null;
    }
}
