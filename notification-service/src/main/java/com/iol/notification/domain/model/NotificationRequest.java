package com.iol.notification.domain.model;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;

/**
 * Value object carrying the intent to send a notification.
 * The {@code payload} map holds type-specific fields (phoneNumber, body, to, subject, etc.)
 * without requiring a parallel class hierarchy in the domain.
 *
 * Constructed from HTTP DTO at the infrastructure boundary before reaching domain logic.
 */
public record NotificationRequest(
        String tenantId,
        String projectId,
        NotificationType type,
        Map<String, String> payload) {

    public NotificationRequest {
        Objects.requireNonNull(tenantId,  "tenantId required");
        Objects.requireNonNull(projectId, "projectId required");
        Objects.requireNonNull(type,      "type required");
        payload = Collections.unmodifiableMap(Objects.requireNonNull(payload, "payload required"));
    }
}
