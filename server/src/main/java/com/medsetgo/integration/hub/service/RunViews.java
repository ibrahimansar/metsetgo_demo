package com.medsetgo.integration.hub.service;

import com.medsetgo.integration.hub.model.SyncRun;

public final class RunViews {

    private RunViews() {
    }

    public static Dtos.RunView of(SyncRun run) {
        return IntegrationAdminService.view(run);
    }
}
