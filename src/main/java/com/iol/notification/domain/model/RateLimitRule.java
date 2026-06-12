package com.iol.notification.domain.model;

/**
 * A configured rate limit rule: how many requests are allowed in a given time window
 * for requests matching this tenant/project/path pattern.
 *
 * Patterns support "*" for tenant/project and "/**" for path to act as catch-all defaults.
 */
public record RateLimitRule(
        String tenant,
        String project,
        String path,
        long limit,
        long windowSeconds) {

    /** True if this rule applies to the given key. */
    public boolean matches(RateLimitKey key) {
        return matchesSegment(tenant, key.tenantId())
            && matchesSegment(project, key.projectId())
            && matchesPath(path, key.path());
    }

    /**
     * Higher specificity = more specific rule.
     * Used to resolve which rule wins when multiple rules match the same key.
     *
     * Scoring: exact tenant = 4, exact project = 2, exact path = 1.
     * A rule that matches everything ("*", "*", "/**") scores 0.
     */
    public int specificity() {
        int score = 0;
        if (!"*".equals(tenant))   score += 4;
        if (!"*".equals(project))  score += 2;
        if (!"/**".equals(path))   score += 1;
        return score;
    }

    private boolean matchesSegment(String pattern, String value) {
        return "*".equals(pattern) || pattern.equals(value);
    }

    private boolean matchesPath(String pattern, String value) {
        return "/**".equals(pattern) || pattern.equals(value);
    }
}
