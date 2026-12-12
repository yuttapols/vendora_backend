package com.vendora.common.tenant;

import java.util.Optional;
import java.util.function.Supplier;

public final class TenantContext {

    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<>();

    private TenantContext() {}

    public static Optional<Long> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static long require() {
        Long id = CURRENT.get();
        if (id == null) {
            throw new IllegalStateException("No tenant in context");
        }
        return id;
    }

    public static <T> T callAs(long companyId, Supplier<T> work) {
        Long previous = CURRENT.get();
        CURRENT.set(companyId);
        try {
            return work.get();
        } finally {
            restore(previous);
        }
    }

    public static void runAs(long companyId, Runnable work) {
        callAs(companyId, () -> {
            work.run();
            return null;
        });
    }

    static void set(long companyId) {
        CURRENT.set(companyId);
    }

    static void clear() {
        CURRENT.remove();
    }

    private static void restore(Long previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }
}
