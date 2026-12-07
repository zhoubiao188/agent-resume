package io.agentresume.agent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "agent")
public record AgentProperties(
        String dataDir,
        String downstreamUrl,
        String owner,
        long sseHeartbeatMs,
        String defaultDurability,
        Demo demo
) {

    public AgentProperties {
        dataDir = blank(dataDir, "./data/agent");
        downstreamUrl = blank(downstreamUrl, "http://localhost:8082");
        owner = blank(owner, "agent-service");
        sseHeartbeatMs = sseHeartbeatMs <= 0 ? 10_000 : sseHeartbeatMs;
        defaultDurability = blank(defaultDurability, "DURABLE");
        demo = demo == null ? new Demo("", "AFTER_TOOL", false) : demo;
    }

    public record Demo(String crashStep, String crashMode, boolean hardCrash) {

        public Demo {
            crashStep = crashStep == null ? "" : crashStep;
            crashMode = blank(crashMode, "AFTER_TOOL");
        }
    }

    private static String blank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
