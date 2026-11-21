package com.medsetgo.notify;

import com.medsetgo.tenant.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A note on a case between the people working it — the hospital call, the missing screw, the swap. */
@Entity
@Table(name = "case_comment")
public class CaseComment implements TenantOwned {

    @org.hibernate.annotations.TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    @Id
    private String id = UUID.randomUUID().toString();
    private String caseId;
    private String author;
    private String authorName;
    @Column(length = 4000)
    private String body;
    private Instant createdAt = Instant.now();

    protected CaseComment() {
    }

    public CaseComment(String caseId, String author, String authorName, String body) {
        this.caseId = caseId;
        this.author = author;
        this.authorName = authorName;
        this.body = body;
    }

    @Override
    public String getTenantId() { return tenantId; }
    public String getId() { return id; }
    public String getCaseId() { return caseId; }
    public String getAuthor() { return author; }
    public String getAuthorName() { return authorName; }
    public String getBody() { return body; }
    public Instant getCreatedAt() { return createdAt; }
}
