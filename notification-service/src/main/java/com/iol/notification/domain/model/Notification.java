package com.iol.notification.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Base class for all notification types.
 *
 * Sealed so the compiler enforces exhaustive handling — adding a new channel
 * requires adding a new permitted subclass here, which surfaces all switch
 * statements that need updating.
 */
public sealed class Notification
        permits SmsNotification, EmailNotification, ChatNotification, PushNotification {

    private final String id;
    private final String tenantId;
    private final String projectId;
    private final NotificationType type;
    private final Instant createdAt;

    protected Notification(String tenantId, String projectId, NotificationType type) {
        this.id        = UUID.randomUUID().toString();
        this.tenantId  = Objects.requireNonNull(tenantId,  "tenantId required");
        this.projectId = Objects.requireNonNull(projectId, "projectId required");
        this.type      = Objects.requireNonNull(type,      "type required");
        this.createdAt = Instant.now();
    }

    public String getId()           { return id; }
    public String getTenantId()     { return tenantId; }
    public String getProjectId()    { return projectId; }
    public NotificationType getType() { return type; }
    public Instant getCreatedAt()   { return createdAt; }
}
