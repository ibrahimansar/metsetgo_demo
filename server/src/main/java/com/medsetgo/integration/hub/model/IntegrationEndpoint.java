package com.medsetgo.integration.hub.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One API call on a connection, bound to one canonical entity: how to call it,
 * where the records are in the response, how to page, and how each field maps.
 */
@Entity
@Table(name = "integration_endpoint")
public class IntegrationEndpoint {

    @Id
    private String id = UUID.randomUUID().toString();

    @Column(nullable = false)
    private String tenantId;

    @Column(nullable = false)
    private String connectionId;

    private String name;

    @Enumerated(EnumType.STRING)
    private CanonicalEntity entity;

    @Enumerated(EnumType.STRING)
    private Direction direction = Direction.INBOUND;

    private String method = "GET";

    /** Relative to the connection base URL. May contain {{placeholders}} for fan-out or outbound values. */
    @Column(length = 2000)
    private String path;

    @Column(length = 4000)
    private String queryParamsJson;

    @Column(length = 4000)
    private String headersJson;

    /** JSON body template. Outbound: rendered from our request. Inbound POST: import parameters. */
    @Column(length = 20000)
    private String requestBodyTemplate;

    /** Dot path to the array of records, e.g. {@code d.results}, {@code MATNRLIST}. Empty means the root. */
    private String recordsPath;

    @Enumerated(EnumType.STRING)
    private PaginationType paginationType = PaginationType.NONE;
    private String pageParam;
    private String pageSizeParam;
    private int pageSize = 100;
    private int pageStart = 0;
    private String nextLinkPath;
    private int maxPages = 50;

    /** Call this endpoint once per mirrored record of this entity, e.g. a BOM per kit template. */
    @Enumerated(EnumType.STRING)
    private CanonicalEntity fanOutEntity;

    /** Optional record filter: keep only records where this path equals one of the comma separated values. */
    private String filterPath;
    private String filterValue;

    @Enumerated(EnumType.STRING)
    private SyncMode syncMode = SyncMode.FULL;

    /** 0 = manual only. */
    private int scheduleMinutes;

    private boolean enabled = true;

    // ------------------------------------------------- error detection (BAPI RETURN etc.)

    /** Path to a value or array that signals errors even on HTTP 200, e.g. {@code RETURN}. */
    private String responseErrorPath;
    /** Field inside each element to test, e.g. {@code TYPE}. Empty tests the element itself. */
    private String responseErrorField;
    /** Comma separated values meaning failure, e.g. {@code E,A}. */
    private String responseErrorValues;
    /** Field holding the human readable error, e.g. {@code MESSAGE}. */
    private String responseErrorMessageField;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "integration_field_mapping", joinColumns = @JoinColumn(name = "endpoint_id"))
    @OrderColumn(name = "position")
    private List<FieldMapping> mappings = new ArrayList<>();

    /** Last sample payload fetched or pasted during discovery (truncated). */
    @Column(length = 200000)
    private String sampleJson;

    /** Inferred source fields: JSON array of {path,type,sample,coverage}. */
    @Column(length = 100000)
    private String discoveredSchemaJson;
    private Instant discoveredAt;

    private Instant lastSyncAt;
    private String lastSyncStatus;
    @Column(length = 2000)
    private String lastSyncMessage;

    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    public IntegrationEndpoint() {
    }

    public IntegrationEndpoint(String tenantId, String connectionId, String name, CanonicalEntity entity) {
        this.tenantId = tenantId;
        this.connectionId = connectionId;
        this.name = name;
        this.entity = entity;
        this.direction = entity.getDirection();
        this.method = entity.getDirection() == Direction.OUTBOUND ? "POST" : "GET";
    }

    public void touch() { this.updatedAt = Instant.now(); }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getConnectionId() { return connectionId; }
    public void setConnectionId(String connectionId) { this.connectionId = connectionId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public CanonicalEntity getEntity() { return entity; }
    public void setEntity(CanonicalEntity entity) { this.entity = entity; this.direction = entity.getDirection(); }
    public Direction getDirection() { return direction; }
    public String getMethod() { return method; }
    public void setMethod(String method) { this.method = method; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getQueryParamsJson() { return queryParamsJson; }
    public void setQueryParamsJson(String queryParamsJson) { this.queryParamsJson = queryParamsJson; }
    public String getHeadersJson() { return headersJson; }
    public void setHeadersJson(String headersJson) { this.headersJson = headersJson; }
    public String getRequestBodyTemplate() { return requestBodyTemplate; }
    public void setRequestBodyTemplate(String requestBodyTemplate) { this.requestBodyTemplate = requestBodyTemplate; }
    public String getRecordsPath() { return recordsPath; }
    public void setRecordsPath(String recordsPath) { this.recordsPath = recordsPath; }
    public PaginationType getPaginationType() { return paginationType; }
    public void setPaginationType(PaginationType paginationType) { this.paginationType = paginationType; }
    public String getPageParam() { return pageParam; }
    public void setPageParam(String pageParam) { this.pageParam = pageParam; }
    public String getPageSizeParam() { return pageSizeParam; }
    public void setPageSizeParam(String pageSizeParam) { this.pageSizeParam = pageSizeParam; }
    public int getPageSize() { return pageSize; }
    public void setPageSize(int pageSize) { this.pageSize = pageSize; }
    public int getPageStart() { return pageStart; }
    public void setPageStart(int pageStart) { this.pageStart = pageStart; }
    public String getNextLinkPath() { return nextLinkPath; }
    public void setNextLinkPath(String nextLinkPath) { this.nextLinkPath = nextLinkPath; }
    public int getMaxPages() { return maxPages; }
    public void setMaxPages(int maxPages) { this.maxPages = maxPages; }
    public CanonicalEntity getFanOutEntity() { return fanOutEntity; }
    public void setFanOutEntity(CanonicalEntity fanOutEntity) { this.fanOutEntity = fanOutEntity; }
    public String getFilterPath() { return filterPath; }
    public void setFilterPath(String filterPath) { this.filterPath = filterPath; }
    public String getFilterValue() { return filterValue; }
    public void setFilterValue(String filterValue) { this.filterValue = filterValue; }
    public SyncMode getSyncMode() { return syncMode; }
    public void setSyncMode(SyncMode syncMode) { this.syncMode = syncMode; }
    public int getScheduleMinutes() { return scheduleMinutes; }
    public void setScheduleMinutes(int scheduleMinutes) { this.scheduleMinutes = scheduleMinutes; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getResponseErrorPath() { return responseErrorPath; }
    public void setResponseErrorPath(String responseErrorPath) { this.responseErrorPath = responseErrorPath; }
    public String getResponseErrorField() { return responseErrorField; }
    public void setResponseErrorField(String responseErrorField) { this.responseErrorField = responseErrorField; }
    public String getResponseErrorValues() { return responseErrorValues; }
    public void setResponseErrorValues(String responseErrorValues) { this.responseErrorValues = responseErrorValues; }
    public String getResponseErrorMessageField() { return responseErrorMessageField; }
    public void setResponseErrorMessageField(String responseErrorMessageField) { this.responseErrorMessageField = responseErrorMessageField; }
    public List<FieldMapping> getMappings() { return mappings; }
    public void setMappings(List<FieldMapping> mappings) { this.mappings.clear(); if (mappings != null) this.mappings.addAll(mappings); }
    public String getSampleJson() { return sampleJson; }
    public void setSampleJson(String sampleJson) { this.sampleJson = sampleJson; }
    public String getDiscoveredSchemaJson() { return discoveredSchemaJson; }
    public void setDiscoveredSchemaJson(String discoveredSchemaJson) { this.discoveredSchemaJson = discoveredSchemaJson; }
    public Instant getDiscoveredAt() { return discoveredAt; }
    public void setDiscoveredAt(Instant discoveredAt) { this.discoveredAt = discoveredAt; }
    public Instant getLastSyncAt() { return lastSyncAt; }
    public void setLastSyncAt(Instant lastSyncAt) { this.lastSyncAt = lastSyncAt; }
    public String getLastSyncStatus() { return lastSyncStatus; }
    public void setLastSyncStatus(String lastSyncStatus) { this.lastSyncStatus = lastSyncStatus; }
    public String getLastSyncMessage() { return lastSyncMessage; }
    public void setLastSyncMessage(String lastSyncMessage) { this.lastSyncMessage = lastSyncMessage; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
