package com.iol.notification.infrastructure.web.dto;

import jakarta.validation.constraints.NotBlank;

public class SmsNotificationRequestDto extends NotificationRequestDto {

    @NotBlank(message = "phoneNumber is required")
    private String phoneNumber;

    @NotBlank(message = "body is required")
    private String body;

    public String getPhoneNumber() { return phoneNumber; }
    public void   setPhoneNumber(String phoneNumber) { this.phoneNumber = phoneNumber; }

    public String getBody() { return body; }
    public void   setBody(String body) { this.body = body; }
}
