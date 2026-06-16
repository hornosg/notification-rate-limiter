package com.iol.notification.domain.port;

import com.iol.notification.domain.model.NotificationRequest;
import com.iol.notification.domain.model.NotificationType;

/**
 * Out-port: driven side contract for a notification delivery channel.
 *
 * Each channel (SMS, EMAIL, CHAT, PUSH) provides an interface that extends this one.
 * The application layer selects the right implementation via {@link #supports(NotificationType)}.
 *
 * The domain defines this contract; infrastructure implements it.
 */
public interface SendNotificationOut {

    /**
     * Delivers the notification. Implementations handle their own retry / error logic.
     *
     * @param request the notification to send
     */
    void send(NotificationRequest request);

    /**
     * @param type the notification channel type
     * @return     true if this gateway handles the given type
     */
    boolean supports(NotificationType type);
}
