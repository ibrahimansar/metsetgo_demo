package com.medsetgo.audit;

/** Every administrative change worth answering "who did that, and when?" about. */
public enum AuditAction {
    // Access
    ROLE_CREATED("Access", "Role created"),
    ROLE_UPDATED("Access", "Role changed"),
    ROLE_RESET("Access", "Role reset to default"),
    ROLE_DELETED("Access", "Role deleted"),
    USER_CREATED("Users", "User created"),
    USER_UPDATED("Users", "User changed"),
    USER_DISABLED("Users", "User disabled"),
    USER_ENABLED("Users", "User enabled"),
    PASSWORD_RESET("Users", "Password reset by an administrator"),
    // Customers
    CUSTOMER_CREATED("Customer", "Customer created"),
    CUSTOMER_UPDATED("Customer", "Customer changed"),
    CUSTOMER_DISABLED("Customer", "Customer disabled"),
    CUSTOMER_ENABLED("Customer", "Customer enabled"),
    // Integration
    CONNECTION_CREATED("Integration", "Connection created"),
    CONNECTION_UPDATED("Integration", "Connection changed"),
    CONNECTION_DELETED("Integration", "Connection deleted"),
    OAUTH_AUTHORIZED("Integration", "OAuth consent granted"),
    OAUTH_TOKENS_CLEARED("Integration", "OAuth tokens forgotten"),
    ENDPOINT_CREATED("Integration", "Endpoint created"),
    ENDPOINT_UPDATED("Integration", "Endpoint changed"),
    ENDPOINT_DELETED("Integration", "Endpoint deleted"),
    MAPPING_CHANGED("Integration", "Field mapping changed"),
    CAPABILITY_SWITCHED("Integration", "Capability switched to another source"),
    // Settings
    CURRENCY_SETTINGS_CHANGED("Settings", "Currency settings changed"),
    BOOKING_SETTINGS_CHANGED("Settings", "Booking settings changed"),
    EXCHANGE_RATE_SET("Settings", "Exchange rate set"),
    EXCHANGE_RATE_REMOVED("Settings", "Exchange rate removed"),
    // Security
    SIGN_IN("Security", "Signed in"),
    SIGN_IN_FAILED("Security", "Sign-in failed"),
    OWN_PASSWORD_CHANGED("Security", "Changed own password");

    private final String category;
    private final String label;

    AuditAction(String category, String label) {
        this.category = category;
        this.label = label;
    }

    public String getCategory() { return category; }
    public String getLabel() { return label; }
}
