package com.iol.notification.infrastructure.web.dto;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.constraints.NotNull;

/**
 * Abstract base DTO for incoming notification requests.
 *
 * Jackson uses the {@code "type"} field as a discriminator to deserialize
 * to the correct subclass. This eliminates a manual switch/if-else in the
 * controller and lets the framework enforce the polymorphism.
 */
@JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        property = "type",
        visible = true   // keeps "type" in the deserialized object so the controller can read it
)
@JsonSubTypes({
        @JsonSubTypes.Type(value = SmsNotificationRequestDto.class,   name = "SMS"),
        @JsonSubTypes.Type(value = EmailNotificationRequestDto.class, name = "EMAIL"),
        @JsonSubTypes.Type(value = ChatNotificationRequestDto.class,  name = "CHAT"),
        @JsonSubTypes.Type(value = PushNotificationRequestDto.class,  name = "PUSH")
})
public abstract class NotificationRequestDto {

    @NotNull(message = "type is required")
    private String type;

    public String getType() { return type; }
    public void   setType(String type) { this.type = type; }
}
