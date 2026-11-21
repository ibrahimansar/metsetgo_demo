package com.medsetgo.tenant;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** A customer of MedsetGo. Its id is the discriminator on every operational row. */
@Entity
@Table(name = "tenant")
public class Tenant {

    @Id
    private String id;

    private String name;

    private String industry;

    private String contactEmail;

    private boolean active = true;

    private Instant createdAt = Instant.now();

    protected Tenant() {
    }

    public Tenant(String id, String name, String industry, String contactEmail) {
        this.id = id;
        this.name = name;
        this.industry = industry;
        this.contactEmail = contactEmail;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getIndustry() { return industry; }
    public void setIndustry(String industry) { this.industry = industry; }
    public String getContactEmail() { return contactEmail; }
    public void setContactEmail(String contactEmail) { this.contactEmail = contactEmail; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
}
