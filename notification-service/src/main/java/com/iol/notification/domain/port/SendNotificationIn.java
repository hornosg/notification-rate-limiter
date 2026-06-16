package com.iol.notification.domain.port;

import com.iol.notification.domain.model.NotificationRequest;
import com.iol.notification.domain.model.NotificationResult;

/**
 * In-port: driving side contract for sending a notification.
 *
 * Controllers depend on this interface; the application layer implements it.
 * Never throws a checked exception — implementation wraps failures in the result status.
 */
public interface SendNotificationIn {

    /**
     * @param request the notification to send
     * @return        the outcome, including the assigned id and final status
     */
    NotificationResult send(NotificationRequest request);
}
