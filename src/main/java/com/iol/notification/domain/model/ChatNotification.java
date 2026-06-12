package com.iol.notification.domain.model;

import java.util.Objects;

public final class ChatNotification extends Notification {

    private final String channelId;
    private final String body;

    public ChatNotification(String tenantId, String projectId, String channelId, String body) {
        super(tenantId, projectId, NotificationType.CHAT);
        this.channelId = Objects.requireNonNull(channelId, "channelId required");
        this.body      = Objects.requireNonNull(body,      "body required");
    }

    public String getChannelId() { return channelId; }
    public String getBody()      { return body; }
}
