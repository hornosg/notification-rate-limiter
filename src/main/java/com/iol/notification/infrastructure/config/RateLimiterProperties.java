package com.iol.notification.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Binds the {@code rate-limiter.rules} section of application.yml to a typed Java object.
 *
 * Each rule specifies which tenant/project/path combination is subject to which limit.
 * Rules support "*" (tenant, project) and "/**" (path) as catch-all wildcards.
 */
@ConfigurationProperties(prefix = "rate-limiter")
public class RateLimiterProperties {

    private List<RuleConfig> rules = new ArrayList<>();

    public List<RuleConfig> getRules() { return rules; }
    public void setRules(List<RuleConfig> rules) { this.rules = rules; }

    public static class RuleConfig {
        private String tenant;
        private String project;
        private String path;
        private long limit;
        private long windowSeconds;

        public String getTenant()        { return tenant; }
        public void   setTenant(String t){ this.tenant = t; }

        public String getProject()        { return project; }
        public void   setProject(String p){ this.project = p; }

        public String getPath()        { return path; }
        public void   setPath(String p){ this.path = p; }

        public long getLimit()        { return limit; }
        public void setLimit(long l)  { this.limit = l; }

        public long getWindowSeconds()        { return windowSeconds; }
        public void setWindowSeconds(long ws) { this.windowSeconds = ws; }
    }
}
