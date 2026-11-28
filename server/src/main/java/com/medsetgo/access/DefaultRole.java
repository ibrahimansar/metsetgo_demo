package com.medsetgo.access;

import java.util.EnumSet;
import java.util.Set;

import static com.medsetgo.access.Permission.*;

/**
 * The roles every customer starts with. Each customer gets its own copy, which
 * its administrator may change — except the customer administrator, which is
 * locked to everything (bar placing bookings, which is the rep's job) so a
 * customer can never configure itself out of its own account.
 *
 * The two working roles mirror an online order: the sales rep places bookings
 * and follows them as orders; customer service processes each reservation —
 * each item — from allocation to completion.
 */
public enum DefaultRole {

    CUSTOMER_ADMIN("Customer administrator", "Everything except placing bookings, including users, roles and settings.", true,
            EnumSet.complementOf(EnumSet.of(Permission.CASE_BOOK))),
    SALES_REP("Sales representative", "Places bookings for hospitals and follows each one: requested, reserved, provisioned.", false,
            EnumSet.of(BOOKING_VIEW, CASE_BOOK, CASE_CANCEL)),
    CUSTOMER_SERVICE("Customer service", "Processes every reservation: allocate, ship, take back, inspect, complete. Set builds belong to the warehouse.", false,
            EnumSet.of(BOOKING_VIEW, CASE_VIEW, CASE_RESERVE, CASE_CANCEL, DISPATCH, RETURN_INSPECT, KITS_VIEW,
                    DEMAND_VIEW, DEMAND_FULFIL, INVOICE, PENDING_VIEW, PENDING_RESOLVE));

    private final String label;
    private final String description;
    private final boolean locked;
    private final Set<Permission> permissions;

    DefaultRole(String label, String description, boolean locked, Set<Permission> permissions) {
        this.label = label;
        this.description = description;
        this.locked = locked;
        this.permissions = permissions;
    }

    public String key() { return name().toLowerCase().replace('_', '-'); }
    public String getLabel() { return label; }
    public String getDescription() { return description; }
    public boolean isLocked() { return locked; }
    public Set<Permission> getPermissions() { return EnumSet.copyOf(permissions); }
}
