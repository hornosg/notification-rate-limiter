package com.iol.notification.application;

import com.iol.notification.domain.model.NotificationRequest;
import com.iol.notification.domain.model.NotificationResult;
import com.iol.notification.domain.model.NotificationType;
import com.iol.notification.domain.port.SendNotificationOut;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * Pure unit tests for {@link SendNotificationUseCase}.
 *
 * No Spring context. Gateways are mocked — tests exercise only the
 * strategy selection logic, result construction, and error cases.
 */
@ExtendWith(MockitoExtension.class)
class SendNotificationUseCaseTest {

    @Mock
    private SendNotificationOut smsGateway;

    @Mock
    private SendNotificationOut emailGateway;

    private static final NotificationRequest SMS_REQUEST = new NotificationRequest(
            "acme", "project-a", NotificationType.SMS,
            Map.of("phoneNumber", "+1234567890", "body", "Hello"));

    private static final NotificationRequest EMAIL_REQUEST = new NotificationRequest(
            "acme", "project-a", NotificationType.EMAIL,
            Map.of("to", "user@example.com", "subject", "Hi", "body", "Hello"));

    // ---- strategy selection -------------------------------------------------

    @Test
    void selectsGatewayThatSupportsType() {
        when(smsGateway.supports(NotificationType.SMS)).thenReturn(true);
        when(emailGateway.supports(NotificationType.SMS)).thenReturn(false);

        SendNotificationUseCase useCase = new SendNotificationUseCase(List.of(emailGateway, smsGateway));

        useCase.send(SMS_REQUEST);

        verify(smsGateway).send(SMS_REQUEST);
        verify(emailGateway, never()).send(any()); // supports() is called but send() must not be
    }

    @Test
    void onlyMatchingGatewayReceivesSend() {
        when(smsGateway.supports(NotificationType.EMAIL)).thenReturn(false);
        when(emailGateway.supports(NotificationType.EMAIL)).thenReturn(true);

        SendNotificationUseCase useCase = new SendNotificationUseCase(List.of(smsGateway, emailGateway));

        useCase.send(EMAIL_REQUEST);

        verify(emailGateway).send(EMAIL_REQUEST);
        verify(smsGateway, never()).send(any());
    }

    // ---- result construction ------------------------------------------------

    @Test
    void resultHasAcceptedStatus() {
        when(smsGateway.supports(NotificationType.SMS)).thenReturn(true);

        SendNotificationUseCase useCase = new SendNotificationUseCase(List.of(smsGateway));

        NotificationResult result = useCase.send(SMS_REQUEST);

        assertThat(result.status()).isEqualTo("ACCEPTED");
    }

    @Test
    void resultTypeMatchesRequest() {
        when(smsGateway.supports(NotificationType.SMS)).thenReturn(true);

        SendNotificationUseCase useCase = new SendNotificationUseCase(List.of(smsGateway));

        NotificationResult result = useCase.send(SMS_REQUEST);

        assertThat(result.type()).isEqualTo(NotificationType.SMS);
    }

    @Test
    void resultIdIsNonEmptyUuid() {
        when(smsGateway.supports(NotificationType.SMS)).thenReturn(true);

        SendNotificationUseCase useCase = new SendNotificationUseCase(List.of(smsGateway));

        NotificationResult result = useCase.send(SMS_REQUEST);

        assertThat(result.id()).isNotBlank();
        // Validate UUID format
        assertThat(result.id()).matches(
                "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    @Test
    void eachSendProducesUniqueId() {
        when(smsGateway.supports(NotificationType.SMS)).thenReturn(true);

        SendNotificationUseCase useCase = new SendNotificationUseCase(List.of(smsGateway));

        String id1 = useCase.send(SMS_REQUEST).id();
        String id2 = useCase.send(SMS_REQUEST).id();

        assertThat(id1).isNotEqualTo(id2);
    }

    // ---- no gateway registered ----------------------------------------------

    @Test
    void throwsWhenNoGatewaySupportsType() {
        when(smsGateway.supports(NotificationType.PUSH)).thenReturn(false);

        SendNotificationUseCase useCase = new SendNotificationUseCase(List.of(smsGateway));

        NotificationRequest pushRequest = new NotificationRequest(
                "acme", "project-a", NotificationType.PUSH,
                Map.of("deviceToken", "token-123", "title", "Hi", "body", "Hello"));

        assertThatThrownBy(() -> useCase.send(pushRequest))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No gateway registered for type: PUSH");
    }

    @Test
    void throwsWhenGatewayListIsEmpty() {
        SendNotificationUseCase useCase = new SendNotificationUseCase(List.of());

        assertThatThrownBy(() -> useCase.send(SMS_REQUEST))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No gateway registered for type: SMS");
    }

    // ---- gateway exception propagation -------------------------------------

    @Test
    void propagatesGatewayException() {
        when(smsGateway.supports(NotificationType.SMS)).thenReturn(true);
        doThrow(new RuntimeException("Twilio API down"))
                .when(smsGateway).send(any());

        SendNotificationUseCase useCase = new SendNotificationUseCase(List.of(smsGateway));

        assertThatThrownBy(() -> useCase.send(SMS_REQUEST))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Twilio API down");
    }
}
