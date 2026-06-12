package com.iol.notification.infrastructure.web.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

/**
 * Filter 1 of 2: extracts tenantId and projectId from the JWT Bearer token and stores
 * them as request attributes for downstream filters and controllers to read.
 *
 * <h2>Why no signature verification</h2>
 * This service assumes a trust boundary: an upstream API gateway or auth filter already
 * verified the JWT signature before the request reaches here. The rate limiter is an
 * identity consumer, not an identity verifier. Verifying the signature here would require
 * the signing key and add auth coupling to the rate limiter.
 *
 * <h2>Malformed or absent JWT</h2>
 * If the Authorization header is absent or the token cannot be parsed, the attributes
 * are left unset. {@link RateLimiterFilter} will detect the absence and use the anonymous
 * key, which hits the most restrictive configured rule.
 */
@Component
@Order(1)
public class JwtTenantFilter extends OncePerRequestFilter {

    /** Request attribute name for the tenant ID extracted from the JWT. */
    public static final String ATTR_TENANT_ID  = "rateLimiter.tenantId";

    /** Request attribute name for the project ID extracted from the JWT. */
    public static final String ATTR_PROJECT_ID = "rateLimiter.projectId";

    private final ObjectMapper objectMapper;

    public JwtTenantFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            extractClaims(token).ifPresent(claims -> {
                request.setAttribute(ATTR_TENANT_ID,
                        claims.getOrDefault("tenantId", "anonymous").toString());
                request.setAttribute(ATTR_PROJECT_ID,
                        claims.getOrDefault("projectId", "anonymous").toString());
            });
        }
        // No JWT → attributes stay unset; RateLimiterFilter will use RateLimitKey.anonymous()
        chain.doFilter(request, response);
    }

    /**
     * Decodes the JWT payload (middle segment) from Base64URL and parses it as JSON.
     * Returns empty if the token is malformed or the JSON cannot be parsed.
     *
     * JWT format: header.payload.signature — all segments are Base64URL encoded.
     * We only need the payload (index 1); the signature is irrelevant here.
     */
    @SuppressWarnings("unchecked")
    private Optional<Map<String, Object>> extractClaims(String jwt) {
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) return Optional.empty();
            byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[1]);
            Map<String, Object> claims = objectMapper.readValue(payloadBytes, Map.class);
            return Optional.of(claims);
        } catch (Exception e) {
            // Malformed token: treat as anonymous. Do not log at WARN — this is expected
            // for health checks and unauthenticated probes.
            return Optional.empty();
        }
    }
}
