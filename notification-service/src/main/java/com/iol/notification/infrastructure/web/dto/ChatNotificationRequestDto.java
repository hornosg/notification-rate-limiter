package com.iol.notification.infrastructure.web.dto;

import jakarta.validation.constraints.NotBlank;

public class ChatNotificationRequestDto extends NotificationRequestDto {

    @NotBlank(message = "channelId is required")
    private String channelId;

    @NotBlank(message = "body is required")
    private String body;

    public String getChannelId()          { return channelId; }
    public void   setChannelId(String id) { this.channelId = id; }

    public String getBody()        { return body; }
    public void   setBody(String b){ this.body = b; }
}
