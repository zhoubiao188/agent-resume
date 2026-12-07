package io.agentresume.agent.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
public class ExecutorConfig {

    @Bean(destroyMethod = "shutdown")
    public ExecutorService runExecutor() {
        return Executors.newFixedThreadPool(4, daemon("agent-run-"));
    }

    @Bean(destroyMethod = "shutdownNow")
    public ScheduledExecutorService sseHeartbeatExecutor() {
        return Executors.newScheduledThreadPool(1, daemon("sse-heartbeat-"));
    }

    private static ThreadFactory daemon(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
