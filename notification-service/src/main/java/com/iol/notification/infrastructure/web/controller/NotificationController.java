package com.iol.notification.infrastructure.web.controller;

import com.iol.notification.domain.model.NotificationRequest;
import com.iol.notification.domain.model.NotificationResult;
import com.iol.notification.domain.model.NotificationType;
import com.iol.notification.domain.port.SendNotificationIn;
import com.iol.notification.infrastructure.web.dto.NotificationRequestDto;
import com.iol.notification.infrastructure.web.dto.NotificationResponseDto;
import com.iol.notification.infrastructure.web.filter.JwtTenantFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Accepts notification send requests.
 *
 * By the time a request reaches this controller:
 * - {@link JwtTenantFilter} has set tenantId/projectId as request attributes.
 * - {@link com.iol.notification.infrastructure.web.filter.RateLimiterFilter} has
 *   already checked the rate limit; if exceeded, the request was rejected with 429
 *   before this method is invoked.
 *
 * This controller is intentionally thin: it maps the HTTP DTO to a domain
 * {@link NotificationRequest} and delegates to {@link SendNotificationIn}.
 * No business logic lives here.
 */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final SendNotificationIn sendNotification;

    public NotificationController(SendNotificationIn sendNotification) {
        this.sendNotification = sendNotification;
    }

    @PostMapping
    public ResponseEntity<NotificationResponseDto> send(
            @Valid @RequestBody NotificationRequestDto dto,
            HttpServletRequest httpRequest) {

        String tenantId  = (String) httpRequest.getAttribute(JwtTenantFilter.ATTR_TENANT_ID);
        String projectId = (String) httpRequest.getAttribute(JwtTenantFilter.ATTR_PROJECT_ID);

        // Attributes are null when there is no JWT — use "anonymous" consistently with the filter
        if (tenantId  == null) tenantId  = "anonymous";
        if (projectId == null) projectId = "anonymous";

        NotificationRequest request = new NotificationRequest(
                tenantId,
                projectId,
                NotificationType.valueOf(dto.getType()),
                buildPayload(dto)
        );

        NotificationResult result = sendNotification.send(request);

        return ResponseEntity.accepted()
                .body(new NotificationResponseDto(result.id(), dto.getType(), result.status()));
    }

    /**
     * Converts the DTO to a flat payload map.
     * Using reflection or instanceof chains would be more complex; Jackson's @JsonTypeInfo
     * already handled deserialization into the correct subtype, so we can cast safely.
     */
    private Map<String, String> buildPayload(NotificationRequestDto dto) {
        // Jackson deserialized into the correct subtype — the cast is guaranteed by @JsonTypeInfo
        return switch (dto.getType()) {
            case "SMS" -> {
                var sms = (com.iol.notification.infrastructure.web.dto.SmsNotificationRequestDto) dto;
                yield Map.of("phoneNumber", sms.getPhoneNumber(), "body", sms.getBody());
            }
            case "EMAIL" -> {
                var email = (com.iol.notification.infrastructure.web.dto.EmailNotificationRequestDto) dto;
                yield Map.of("to", email.getTo(), "subject", email.getSubject(), "body", email.getBody());
            }
            case "CHAT" -> {
                var chat = (com.iol.notification.infrastructure.web.dto.ChatNotificationRequestDto) dto;
                yield Map.of("channelId", chat.getChannelId(), "body", chat.getBody());
            }
            case "PUSH" -> {
                var push = (com.iol.notification.infrastructure.web.dto.PushNotificationRequestDto) dto;
                yield Map.of("deviceToken", push.getDeviceToken(), "title", push.getTitle(), "body", push.getBody());
            }
            default -> Map.of();
        };
    }
}
