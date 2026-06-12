package com.iol.notification.infrastructure.gateway;

import com.iol.notification.domain.model.NotificationRequest;
import com.iol.notification.domain.model.NotificationType;
import com.iol.notification.domain.port.EmailGateway;
import org.springframework.stereotype.Component;

import java.util.logging.Logger;

/**
 * EMAIL channel delivery via Gmail API.
 *
 * Currently a stub: logs the intent and returns immediately.
 * TODO: inject GmailClient and call send(to, subject, body)
 */
@Component
public class GmailEmailGateway implements EmailGateway {

    private static final Logger log = Logger.getLogger(GmailEmailGateway.class.getName());

    @Override
    public void send(NotificationRequest request) {
        // TODO: real Gmail API call
        log.info(String.format(
                "GmailEmailGateway.send() — tenant=%s project=%s payload=%s",
                request.tenantId(), request.projectId(), request.payload()
        ));
    }

    @Override
    public boolean supports(NotificationType type) {
        return NotificationType.EMAIL == type;
    }
}
