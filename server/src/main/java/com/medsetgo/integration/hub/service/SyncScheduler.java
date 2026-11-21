package com.medsetgo.integration.hub.service;

import com.medsetgo.integration.hub.model.Direction;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import com.medsetgo.integration.hub.model.SyncRun;
import com.medsetgo.integration.hub.repo.EndpointRepository;
import com.medsetgo.tenant.Tenant;
import com.medsetgo.tenant.TenantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;

/** Runs each inbound endpoint on its own schedule, per active customer. */
@Component
@ConditionalOnProperty(name = "medsetgo.integration.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class SyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(SyncScheduler.class);

    private final EndpointRepository endpoints;
    private final TenantRepository tenants;
    private final SyncService sync;

    public SyncScheduler(EndpointRepository endpoints, TenantRepository tenants, SyncService sync) {
        this.endpoints = endpoints;
        this.tenants = tenants;
        this.sync = sync;
    }

    @Scheduled(fixedDelayString = "${medsetgo.integration.scheduler.tick-ms:60000}", initialDelay = 60000)
    public void tick() {
        Set<String> active = tenants.findAll().stream().filter(Tenant::isActive).map(Tenant::getId).collect(Collectors.toSet());
        Instant now = Instant.now();
        for (IntegrationEndpoint e : endpoints.findByDirectionAndEnabledTrueAndScheduleMinutesGreaterThan(Direction.INBOUND, 0)) {
            if (!active.contains(e.getTenantId())) continue;
            boolean due = e.getLastSyncAt() == null || e.getLastSyncAt().plus(Duration.ofMinutes(e.getScheduleMinutes())).isBefore(now);
            if (!due) continue;
            try {
                sync.sync(e.getTenantId(), e.getId(), SyncRun.Trigger.SCHEDULED);
            } catch (RuntimeException ex) {
                log.warn("Scheduled sync of {} ({}) skipped: {}", e.getName(), e.getTenantId(), ex.getMessage());
            }
        }
    }
}
