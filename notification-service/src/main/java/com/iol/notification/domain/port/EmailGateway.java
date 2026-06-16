package com.iol.notification.domain.port;

/**
 * Out-port for EMAIL channel delivery (Gmail, SendGrid, etc.).
 * Infrastructure provides the concrete implementation.
 */
public interface EmailGateway extends SendNotificationOut {}
