package io.agentresume.agent.config;

import io.agentresume.core.FileLeaseManager;
import io.agentresume.core.FileRunStore;
import io.agentresume.core.JournalStore;
import io.agentresume.core.LeaseManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

@Configuration
public class AgentConfig {

    @Bean
    public JournalStore journalStore(AgentProperties properties) {
        return new FileRunStore(Path.of(properties.dataDir()));
    }

    @Bean
    public LeaseManager leaseManager(AgentProperties properties) {
        return new FileLeaseManager(Path.of(properties.dataDir()));
    }
}
