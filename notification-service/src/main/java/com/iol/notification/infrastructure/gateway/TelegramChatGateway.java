package com.iol.notification.infrastructure.gateway;

import com.iol.notification.domain.model.NotificationRequest;
import com.iol.notification.domain.model.NotificationType;
import com.iol.notification.domain.port.ChatGateway;
import org.springframework.stereotype.Component;

import java.util.logging.Logger;

/**
 * CHAT channel delivery via Telegram Bot API.
 *
 * Currently a stub: logs the intent and returns immediately.
 * TODO: inject TelegramBotClient and call sendMessage(chatId, text)
 */
@Component
public class TelegramChatGateway implements ChatGateway {

    private static final Logger log = Logger.getLogger(TelegramChatGateway.class.getName());

    @Override
    public void send(NotificationRequest request) {
        // TODO: real Telegram Bot API call
        log.info(String.format(
                "TelegramChatGateway.send() — tenant=%s project=%s payload=%s",
                request.tenantId(), request.projectId(), request.payload()
        ));
    }

    @Override
    public boolean supports(NotificationType type) {
        return NotificationType.CHAT == type;
    }
}
