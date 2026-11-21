package com.medsetgo.notify;

/** What a notification is about. Users choose per category how they hear about it. */
public enum NotificationCategory {
    BOOKINGS("New bookings", "A case was booked that you need to act on, or was booked for you.", true, false),
    RESERVATIONS("Reservations", "Trays were held for a case, or need to be.", true, false),
    WAREHOUSE("Warehouse work", "A case reached your step: set build, dispatch, return, inspection.", true, false),
    ON_DEMAND("On-demand orders", "Something a booking was short of was raised, made ready or refused.", true, true),
    DELIVERY("Delivery", "Trays dispatched and delivered to the hospital.", true, false),
    FINANCE("Discrepancies & invoicing", "Inspection found something missing, or a case is ready to invoice.", true, false),
    CANCELLATIONS("Cancellations", "A case you were involved in was cancelled.", true, true),
    REMINDERS("Surgery reminders", "A surgery is close and its trays are not where they should be.", true, true),
    COMMENTS("Comments", "Someone commented on a case you are involved in.", true, false),
    MENTIONS("Mentions", "Someone @mentioned you.", true, true),
    INTEGRATION("Integration health", "A customer's integration sync failed (platform admins).", true, true);

    private final String label;
    private final String description;
    private final boolean defaultInApp;
    private final boolean defaultEmail;

    NotificationCategory(String label, String description, boolean defaultInApp, boolean defaultEmail) {
        this.label = label;
        this.description = description;
        this.defaultInApp = defaultInApp;
        this.defaultEmail = defaultEmail;
    }

    public String getLabel() { return label; }
    public String getDescription() { return description; }
    public boolean isDefaultInApp() { return defaultInApp; }
    public boolean isDefaultEmail() { return defaultEmail; }
}
