package com.iol.notification.domain.port;

/**
 * Out-port for SMS channel delivery (Twilio, AWS SNS, etc.).
 * Infrastructure provides the concrete implementation.
 */
public interface SmsGateway extends SendNotificationOut {}
