package com.iol.notification.infrastructure.web.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iol.notification.domain.model.RateLimitKey;
import com.iol.notification.domain.model.RateLimitResult;
import com.iol.notification.domain.port.RateLimiterUseCase;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;

/**
 * Filter 2 of 2: enforces rate limits at the service boundary.
 *
 * Runs after {@link JwtTenantFilter} (Order 2 vs Order 1), so tenantId/projectId
 * are already available as request attributes when this filter executes.
 *
 * On limit exceeded: short-circuits the filter chain, writes HTTP 429 directly to
 * the response, and sets the standard rate limit headers. The request never reaches
 * the controller.
 *
 * On allowed: sets rate limit headers for informational purposes and continues the chain.
 */
@Component
@Order(2)
public class RateLimiterFilter extends OncePerRequestFilter {

    private final RateLimiterUseCase rateLimiter;
    private final ObjectMapper objectMapper;

    public RateLimiterFilter(RateLimiterUseCase rateLimiter, ObjectMapper objectMapper) {
        this.rateLimiter  = rateLimiter;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        RateLimitKey key    = buildKey(request);
        RateLimitResult result = rateLimiter.check(key); // never throws

        if (!result.allowed()) {
            writeRateLimitResponse(response, result);
            return; // short-circuit: do NOT continue the filter chain
        }

        addRateLimitHeaders(response, result);
        chain.doFilter(request, response);
    }

    private RateLimitKey buildKey(HttpServletRequest request) {
        String tenantId  = (String) request.getAttribute(JwtTenantFilter.ATTR_TENANT_ID);
        String projectId = (String) request.getAttribute(JwtTenantFilter.ATTR_PROJECT_ID);
        if (tenantId == null || projectId == null) {
            return RateLimitKey.anonymous(request.getRequestURI());
        }
        return new RateLimitKey(tenantId, projectId, request.getRequestURI());
    }

    private void writeRateLimitResponse(HttpServletResponse response,
                                         RateLimitResult result) throws IOException {
        response.setStatus(429);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        addRateLimitHeaders(response, result);
        Map<String, Object> body = Map.of(
                "status",             429,
                "error",              "Too Many Requests",
                "message",            "Rate limit exceeded. Retry after " + result.retryAfterSeconds() + " seconds.",
                "retryAfterSeconds",  result.retryAfterSeconds()
        );
        objectMapper.writeValue(response.getWriter(), body);
    }

    private void addRateLimitHeaders(HttpServletResponse response, RateLimitResult result) {
        response.setHeader("X-RateLimit-Limit",     String.valueOf(result.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(result.remaining()));
        response.setHeader("X-RateLimit-Reset",     String.valueOf(result.resetEpoch()));
        response.setHeader("Retry-After",           String.valueOf(result.retryAfterSeconds()));
    }
}
