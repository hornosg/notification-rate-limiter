package com.iol.notification.infrastructure.gateway;

import com.iol.notification.domain.model.NotificationRequest;
import com.iol.notification.domain.model.NotificationType;
import com.iol.notification.domain.port.SmsGateway;
import org.springframework.stereotype.Component;

import java.util.logging.Logger;

/**
 * SMS channel delivery via Twilio API.
 *
 * Currently a stub: logs the intent and returns immediately.
 * TODO: inject TwilioClient and call send(from, to, body)
 */
@Component
public class TwilioSmsGateway implements SmsGateway {

    private static final Logger log = Logger.getLogger(TwilioSmsGateway.class.getName());

    @Override
    public void send(NotificationRequest request) {
        // TODO: real Twilio API call
        log.info(String.format(
                "TwilioSmsGateway.send() — tenant=%s project=%s payload=%s",
                request.tenantId(), request.projectId(), request.payload()
        ));
    }

    @Override
    public boolean supports(NotificationType type) {
        return NotificationType.SMS == type;
    }
}
