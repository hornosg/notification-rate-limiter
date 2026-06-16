package com.iol.notification.infrastructure.web.dto;

import jakarta.validation.constraints.NotBlank;

public class PushNotificationRequestDto extends NotificationRequestDto {

    @NotBlank(message = "deviceToken is required")
    private String deviceToken;

    @NotBlank(message = "title is required")
    private String title;

    @NotBlank(message = "body is required")
    private String body;

    public String getDeviceToken()          { return deviceToken; }
    public void   setDeviceToken(String dt) { this.deviceToken = dt; }

    public String getTitle()        { return title; }
    public void   setTitle(String t){ this.title = t; }

    public String getBody()        { return body; }
    public void   setBody(String b){ this.body = b; }
}
