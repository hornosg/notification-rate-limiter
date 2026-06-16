package com.iol.notification.domain.port;

/**
 * Out-port for CHAT channel delivery (Telegram, Slack, etc.).
 * Infrastructure provides the concrete implementation.
 */
public interface ChatGateway extends SendNotificationOut {}
