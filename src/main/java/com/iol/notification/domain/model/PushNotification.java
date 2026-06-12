package com.iol.notification.domain.model;

import java.util.Objects;

public final class PushNotification extends Notification {

    private final String deviceToken;
    private final String title;
    private final String body;

    public PushNotification(String tenantId, String projectId,
                             String deviceToken, String title, String body) {
        super(tenantId, projectId, NotificationType.PUSH);
        this.deviceToken = Objects.requireNonNull(deviceToken, "deviceToken required");
        this.title       = Objects.requireNonNull(title,       "title required");
        this.body        = Objects.requireNonNull(body,        "body required");
    }

    public String getDeviceToken() { return deviceToken; }
    public String getTitle()       { return title; }
    public String getBody()        { return body; }
}
