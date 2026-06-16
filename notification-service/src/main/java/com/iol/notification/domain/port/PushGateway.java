package com.iol.notification.domain.port;

/**
 * Out-port for PUSH notification delivery (Firebase FCM, APNs, etc.).
 * Infrastructure provides the concrete implementation.
 */
public interface PushGateway extends SendNotificationOut {}
