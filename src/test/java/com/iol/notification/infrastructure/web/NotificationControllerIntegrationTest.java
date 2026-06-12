package com.iol.notification.infrastructure.web;

import com.iol.notification.domain.model.NotificationResult;
import com.iol.notification.domain.model.NotificationType;
import com.iol.notification.domain.model.RateLimitResult;
import com.iol.notification.domain.port.RateLimiterUseCase;
import com.iol.notification.domain.port.SendNotificationIn;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for the full filter + controller pipeline.
 *
 * Uses @SpringBootTest to load the full context (real filters, real wiring).
 * RateLimiterUseCase and SendNotification are mocked so we can control
 * rate-limit outcomes and verify both happy-path and 429 paths.
 *
 * JWT tokens below were generated with: base64url({"alg":"none"}).base64url(payload).
 * No signature verification is done, so any well-formed payload is accepted.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class NotificationControllerIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @MockBean
    private RateLimiterUseCase rateLimiterUseCase;

    @MockBean
    private SendNotificationIn sendNotificationIn;

    private static final NotificationResult ACCEPTED_SMS =
            new NotificationResult("test-id", "ACCEPTED", NotificationType.SMS);

    // JWT with {"tenantId":"acme","projectId":"project-a","sub":"user-123"}
    // header: eyJhbGciOiJub25lIiwidHlwIjoiSldUIn0
    // payload: eyJ0ZW5hbnRJZCI6ImFjbWUiLCJwcm9qZWN0SWQiOiJwcm9qZWN0LWEiLCJzdWIiOiJ1c2VyLTEyMyJ9
    private static final String VALID_TOKEN =
            "eyJhbGciOiJub25lIiwidHlwIjoiSldUIn0" +
            ".eyJ0ZW5hbnRJZCI6ImFjbWUiLCJwcm9qZWN0SWQiOiJwcm9qZWN0LWEiLCJzdWIiOiJ1c2VyLTEyMyJ9" +
            ".";

    private static final RateLimitResult ALLOWED =
            new RateLimitResult(true, 10, 9, 3660L, 30L);

    private static final RateLimitResult BLOCKED =
            new RateLimitResult(false, 10, 0, 3660L, 30L);

    // ---- happy path ---------------------------------------------------------

    @Test
    void smsSend_returns202() throws Exception {
        when(rateLimiterUseCase.check(any())).thenReturn(ALLOWED);
        when(sendNotificationIn.send(any())).thenReturn(ACCEPTED_SMS);

        mvc.perform(post("/api/v1/notifications")
                        .header("Authorization", "Bearer " + VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"SMS","phoneNumber":"+1234567890","body":"Hello"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.type").value("SMS"));

        verify(sendNotificationIn).send(any());
    }

    @Test
    void emailSend_returns202() throws Exception {
        when(rateLimiterUseCase.check(any())).thenReturn(ALLOWED);
        when(sendNotificationIn.send(any())).thenReturn(
                new NotificationResult("test-id", "ACCEPTED", NotificationType.EMAIL));

        mvc.perform(post("/api/v1/notifications")
                        .header("Authorization", "Bearer " + VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"EMAIL","to":"user@example.com","subject":"Hi","body":"Hello"}
                                """))
                .andExpect(status().isAccepted());
    }

    // ---- 429 rate limit exceeded --------------------------------------------

    @Test
    void returns429WhenRateLimitExceeded() throws Exception {
        when(rateLimiterUseCase.check(any())).thenReturn(BLOCKED);

        mvc.perform(post("/api/v1/notifications")
                        .header("Authorization", "Bearer " + VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"SMS","phoneNumber":"+1234567890","body":"Hello"}
                                """))
                .andExpect(status().isTooManyRequests());

        verifyNoInteractions(sendNotificationIn);
    }

    @Test
    void rateLimitHeaders_presentOn429() throws Exception {
        when(rateLimiterUseCase.check(any())).thenReturn(BLOCKED);

        mvc.perform(post("/api/v1/notifications")
                        .header("Authorization", "Bearer " + VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"SMS","phoneNumber":"+1234567890","body":"Hello"}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("X-RateLimit-Limit"))
                .andExpect(header().exists("X-RateLimit-Remaining"))
                .andExpect(header().exists("X-RateLimit-Reset"))
                .andExpect(header().exists("Retry-After"));
    }

    // ---- anonymous (no JWT) -------------------------------------------------

    @Test
    void anonymousRequest_usesWildcardRule() throws Exception {
        // No Authorization header → filter leaves attributes unset → RateLimitKey.anonymous()
        // RateLimiterUseCase mock returns allowed regardless of key
        when(rateLimiterUseCase.check(any())).thenReturn(ALLOWED);
        when(sendNotificationIn.send(any())).thenReturn(ACCEPTED_SMS);

        mvc.perform(post("/api/v1/notifications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"SMS","phoneNumber":"+1234567890","body":"Hello"}
                                """))
                .andExpect(status().isAccepted());
    }

    // ---- validation ---------------------------------------------------------

    @Test
    void missingRequiredField_returns400() throws Exception {
        // SMS request without required "phoneNumber" field
        when(rateLimiterUseCase.check(any())).thenReturn(ALLOWED);

        mvc.perform(post("/api/v1/notifications")
                        .header("Authorization", "Bearer " + VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"SMS","body":"Hello"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownType_returns400() throws Exception {
        when(rateLimiterUseCase.check(any())).thenReturn(ALLOWED);

        mvc.perform(post("/api/v1/notifications")
                        .header("Authorization", "Bearer " + VALID_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"UNKNOWN","body":"Hello"}
                                """))
                .andExpect(status().isBadRequest());
    }
}
