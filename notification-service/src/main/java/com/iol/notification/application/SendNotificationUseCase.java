package com.iol.notification.application;

import com.iol.notification.domain.model.NotificationRequest;
import com.iol.notification.domain.model.NotificationResult;
import com.iol.notification.domain.port.SendNotificationIn;
import com.iol.notification.domain.port.SendNotificationOut;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Application service: implements the {@link SendNotificationIn} in-port.
 *
 * Strategy pattern: selects the correct {@link SendNotificationOut} gateway
 * based on {@link com.iol.notification.domain.model.NotificationType}, then delegates.
 *
 * Adding a new channel requires only a new {@code SendNotificationOut} bean
 * with the appropriate {@code supports()} implementation — no changes here.
 */
@Service
public class SendNotificationUseCase implements SendNotificationIn {

    private final List<SendNotificationOut> gateways;

    public SendNotificationUseCase(List<SendNotificationOut> gateways) {
        this.gateways = gateways;
    }

    @Override
    public NotificationResult send(NotificationRequest request) {
        SendNotificationOut gateway = gateways.stream()
                .filter(g -> g.supports(request.type()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "No gateway registered for type: " + request.type()));

        gateway.send(request);

        return new NotificationResult(UUID.randomUUID().toString(), "ACCEPTED", request.type());
    }
}
