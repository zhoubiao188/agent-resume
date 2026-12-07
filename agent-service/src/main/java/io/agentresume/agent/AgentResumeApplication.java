package io.agentresume.agent;

import io.agentresume.agent.config.AgentProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AgentProperties.class)
public class AgentResumeApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentResumeApplication.class, args);
    }
}
