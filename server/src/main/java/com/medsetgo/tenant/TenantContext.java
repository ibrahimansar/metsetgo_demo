package com.medsetgo.tenant;

import java.util.function.Supplier;

/**
 * The customer the current thread is working for.
 *
 * Set by the auth interceptor from the signed-in user, by the sync scheduler per
 * customer, and by the seeder. Hibernate reads it through
 * {@link TenantIdentifierResolver}, so every query on an operational entity is
 * scoped without any repository having to remember to filter.
 */
public final class TenantContext {

    /** Used only when nothing has been set: boot-time code and the original single-tenant tests. */
    public static final String DEFAULT_TENANT = "demo";

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static String current() {
        String tenant = CURRENT.get();
        return tenant == null ? DEFAULT_TENANT : tenant;
    }

    public static boolean isSet() {
        return CURRENT.get() != null;
    }

    public static void set(String tenantId) {
        CURRENT.set(tenantId);
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static <T> T callAs(String tenantId, Supplier<T> work) {
        String previous = CURRENT.get();
        CURRENT.set(tenantId);
        try {
            return work.get();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    public static void runAs(String tenantId, Runnable work) {
        callAs(tenantId, () -> {
            work.run();
            return null;
        });
    }
}
