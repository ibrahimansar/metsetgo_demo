package com.medsetgo.access;

/**
 * Everything a customer's user can be allowed to do. Defined by the product,
 * not by customers: a customer composes roles out of these, it does not invent
 * new verbs. Every customer API declares which of these it needs.
 */
public enum Permission {

    BOOKING_VIEW("Bookings", "View bookings", "See bookings and the status of each item on them."),
    CASE_BOOK("Bookings", "Create bookings", "Place bookings and check availability."),
    CASE_CANCEL("Bookings", "Cancel bookings", "Cancel a booking, or a reservation that has not shipped."),
    CASE_VIEW("Reservations", "View reservations", "See every reservation, its detail and its timeline."),
    CASE_RESERVE("Reservations", "Allocate material", "Reserve kits and stock for a reservation's surgery window."),

    SET_BUILD("Warehouse", "Build sets", "Start, pick and complete set builds."),
    DISPATCH("Warehouse", "Dispatch and deliver", "Post the goods issue and confirm delivery at the hospital."),
    RETURN_INSPECT("Warehouse", "Receive and inspect returns", "Book returns in and count them line by line."),
    KITS_VIEW("Warehouse", "View kit instances", "See every physical tray and where it is."),
    DEMAND_VIEW("Warehouse", "View on-demand orders", "See what bookings were short of."),
    DEMAND_FULFIL("Warehouse", "Work on-demand orders", "Take on, make ready or refuse on-demand orders."),

    INVOICE("Finance", "Invoice and close", "Create the billing document and close the case."),
    PENDING_VIEW("Finance", "View pending reservations", "See discrepancies open against hospitals."),
    PENDING_RESOLVE("Finance", "Resolve pending reservations", "Record the hospital's answer: waive or charge."),

    DATA_SOURCES_VIEW("Platform", "View data sources", "See which system feeds each part of the product."),
    DEMO_CONTROLS("Platform", "Use test controls", "Advance or force a case's status. Testing only."),

    SETTINGS_MANAGE("Administration", "Manage settings", "Currency, exchange rates and other customer-wide settings; read the audit log."),
    USERS_MANAGE("Administration", "Manage users", "Add users, assign roles, reset passwords, disable accounts."),
    ROLES_MANAGE("Administration", "Manage roles", "Create roles and change what each role may do.");

    private final String group;
    private final String label;
    private final String description;

    Permission(String group, String label, String description) {
        this.group = group;
        this.label = label;
        this.description = description;
    }

    public String getGroup() { return group; }
    public String getLabel() { return label; }
    public String getDescription() { return description; }
}
