package com.medsetgo.notify;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A user's override of a category's default channels. Absent row = the category default. */
@Entity
@Table(name = "notification_preference")
public class NotificationPreference {

    @Id
    private String id;
    private String username;
    @Enumerated(EnumType.STRING)
    private NotificationCategory category;
    private boolean inApp;
    private boolean email;

    protected NotificationPreference() {
    }

    public NotificationPreference(String username, NotificationCategory category, boolean inApp, boolean email) {
        this.id = username + ":" + category.name();
        this.username = username;
        this.category = category;
        this.inApp = inApp;
        this.email = email;
    }

    public String getUsername() { return username; }
    public NotificationCategory getCategory() { return category; }
    public boolean isInApp() { return inApp; }
    public boolean isEmail() { return email; }
}
