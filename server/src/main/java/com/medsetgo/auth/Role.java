package com.medsetgo.auth;

public enum Role {
    /** Platform operator: manages customers and their integrations. Sees no operational data. */
    ADMIN,
    /** A customer's own user: runs the surgical kit workflow for that one customer. */
    CUSTOMER
}
