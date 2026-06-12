package com.iol.notification.domain.model;

import java.util.Objects;

/**
 * Composite key that identifies a rate-limiting bucket.
 * Combines tenant, project, and request path to support multi-tenant, multi-project limits.
 */
public record RateLimitKey(String tenantId, String projectId, String path) {

    public RateLimitKey {
        Objects.requireNonNull(tenantId,  "tenantId required");
        Objects.requireNonNull(projectId, "projectId required");
        Objects.requireNonNull(path,      "path required");
    }

    /**
     * Canonical string form used as the counter store key.
     * The colon separator is not valid in tenant/project IDs, so collisions are impossible.
     */
    public String asString() {
        return tenantId + ":" + projectId + ":" + path;
    }

    /** Key for requests that carry no JWT — hits the most restrictive rule. */
    public static RateLimitKey anonymous(String path) {
        return new RateLimitKey("anonymous", "anonymous", path);
    }
}
