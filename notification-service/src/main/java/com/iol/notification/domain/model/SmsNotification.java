package com.iol.notification.domain.model;

import java.util.Objects;

public final class SmsNotification extends Notification {

    private final String phoneNumber;
    private final String body;

    public SmsNotification(String tenantId, String projectId, String phoneNumber, String body) {
        super(tenantId, projectId, NotificationType.SMS);
        this.phoneNumber = Objects.requireNonNull(phoneNumber, "phoneNumber required");
        this.body        = Objects.requireNonNull(body,        "body required");
    }

    public String getPhoneNumber() { return phoneNumber; }
    public String getBody()        { return body; }
}
