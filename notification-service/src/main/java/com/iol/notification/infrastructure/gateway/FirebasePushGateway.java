package com.iol.notification.infrastructure.gateway;

import com.iol.notification.domain.model.NotificationRequest;
import com.iol.notification.domain.model.NotificationType;
import com.iol.notification.domain.port.PushGateway;
import org.springframework.stereotype.Component;

import java.util.logging.Logger;

/**
 * PUSH notification delivery via Firebase FCM.
 *
 * Currently a stub: logs the intent and returns immediately.
 * TODO: inject FirebaseMessagingClient and call send(deviceToken, title, body)
 */
@Component
public class FirebasePushGateway implements PushGateway {

    private static final Logger log = Logger.getLogger(FirebasePushGateway.class.getName());

    @Override
    public void send(NotificationRequest request) {
        // TODO: real Firebase FCM API call
        log.info(String.format(
                "FirebasePushGateway.send() — tenant=%s project=%s payload=%s",
                request.tenantId(), request.projectId(), request.payload()
        ));
    }

    @Override
    public boolean supports(NotificationType type) {
        return NotificationType.PUSH == type;
    }
}
