package com.medsetgo.integration.port;

import com.medsetgo.integration.model.BillingRequest;
import com.medsetgo.integration.model.BillingResult;

public interface BillingPort extends IntegrationPort {

    BillingResult createBillableUsage(BillingRequest request);
}
