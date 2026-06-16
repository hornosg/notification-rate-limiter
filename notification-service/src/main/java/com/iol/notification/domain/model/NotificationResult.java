package com.iol.notification.domain.model;

import java.util.Objects;

/**
 * Value object returned by {@link com.iol.notification.domain.port.SendNotificationIn}.
 * Carries the outcome of a send operation: the assigned id, final status, and channel type.
 */
public record NotificationResult(String id, String status, NotificationType type) {

    public NotificationResult {
        Objects.requireNonNull(id,     "id required");
        Objects.requireNonNull(status, "status required");
        Objects.requireNonNull(type,   "type required");
    }
}
