package io.agentresume.agent;

import com.fasterxml.jackson.databind.JsonNode;
import io.agentresume.agent.api.StartRunRequest;
import io.agentresume.agent.api.StartRunResponse;
import io.agentresume.agent.domain.DurabilityMode;
import io.agentresume.agent.support.InMemoryDownstreamClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(AgentApiTest.FakeConfig.class)
class AgentApiTest {

    private static final Path DATA_DIR;

    static {
        try {
            DATA_DIR = Files.createTempDirectory("agent-api-test");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("agent.data-dir", DATA_DIR::toString);
        registry.add("agent.sse-heartbeat-ms", () -> "1000");
    }

    @Autowired
    TestRestTemplate rest;

    @Autowired
    InMemoryDownstreamClient downstream;

    @BeforeEach
    void resetDownstream() {
        downstream.reset();
    }

    @Test
    void interruptedRunCanBeResumedWithoutDoubleRefund() {
        StartRunResponse start = start(DurabilityMode.DURABLE, "s2-refund");
        String runId = start.runId();

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(state(runId)).isEqualTo("INTERRUPTED"));
        assertThat(downstream.refunds()).hasSize(1);

        rest.exchange("/api/runs/" + runId + "/resume", HttpMethod.POST, HttpEntity.EMPTY, Void.class);

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(state(runId)).isEqualTo("COMPLETED"));

        JsonNode view = rest.getForObject("/api/runs/" + runId, JsonNode.class);
        assertThat(view.path("steps")).hasSize(4);
        assertThat(view.path("steps").get(1).path("replayed").asBoolean()).isTrue();
        assertThat(view.path("summary").asText()).contains("已退款");
        assertThat(downstream.refunds()).hasSize(1);
        assertThat(downstream.notifications()).hasSize(1);
    }

    @Test
    void normalRunCompletesAllSteps() {
        StartRunResponse start = start(DurabilityMode.DURABLE, "");
        String runId = start.runId();

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(state(runId)).isEqualTo("COMPLETED"));

        JsonNode view = rest.getForObject("/api/runs/" + runId, JsonNode.class);
        assertThat(view.path("steps")).hasSize(4);
        assertThat(view.path("steps").get(3).path("status").asText()).isEqualTo("DONE");
        assertThat(downstream.refunds()).hasSize(1);
        assertThat(downstream.notifications()).hasSize(1);
    }

    @Test
    void completedRunCannotBeResumed() {
        StartRunResponse start = start(DurabilityMode.DURABLE, "");
        String runId = start.runId();
        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(state(runId)).isEqualTo("COMPLETED"));

        ResponseEntity<String> response = rest.exchange("/api/runs/" + runId + "/resume",
                HttpMethod.POST, HttpEntity.EMPTY, String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody()).contains("already completed");
    }

    private StartRunResponse start(DurabilityMode mode, String crashStep) {
        StartRunRequest request = new StartRunRequest(
                "ORDER-1001", "alice", 29900, "用户申请退款",
                mode.name(), crashStep, "AFTER_TOOL", false);
        return rest.postForObject("/api/runs", request, StartRunResponse.class);
    }

    private String state(String runId) {
        JsonNode view = rest.getForObject("/api/runs/" + runId, JsonNode.class);
        return view == null ? "missing" : view.path("state").asText();
    }

    @TestConfiguration
    static class FakeConfig {

        @Bean
        @Primary
        InMemoryDownstreamClient downstreamClient() {
            return new InMemoryDownstreamClient();
        }
    }
}
