package com.iol.notification.domain.model;

import java.util.Objects;

public final class EmailNotification extends Notification {

    private final String to;
    private final String subject;
    private final String body;

    public EmailNotification(String tenantId, String projectId,
                              String to, String subject, String body) {
        super(tenantId, projectId, NotificationType.EMAIL);
        this.to      = Objects.requireNonNull(to,      "to required");
        this.subject = Objects.requireNonNull(subject, "subject required");
        this.body    = Objects.requireNonNull(body,    "body required");
    }

    public String getTo()      { return to; }
    public String getSubject() { return subject; }
    public String getBody()    { return body; }
}
