package com.medsetgo.notify;

public enum Severity {
    INFO, SUCCESS, WARNING,
    /** Always shown in-app, whatever the user's preferences: a surgery may be at stake. */
    CRITICAL
}
