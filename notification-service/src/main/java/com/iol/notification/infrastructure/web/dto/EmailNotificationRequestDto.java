package com.iol.notification.infrastructure.web.dto;

import jakarta.validation.constraints.NotBlank;

public class EmailNotificationRequestDto extends NotificationRequestDto {

    @NotBlank(message = "to is required")
    private String to;

    @NotBlank(message = "subject is required")
    private String subject;

    @NotBlank(message = "body is required")
    private String body;

    public String getTo()      { return to; }
    public void   setTo(String to) { this.to = to; }

    public String getSubject()         { return subject; }
    public void   setSubject(String s) { this.subject = s; }

    public String getBody()        { return body; }
    public void   setBody(String b){ this.body = b; }
}
