package com.paylnk.paylink.domain.enums;

// Notification lifecycle states aligned with schema constraint
public enum NotificationStatus {
    PENDING,
    SENT,
    FAILED,
    UNDELIVERED
}