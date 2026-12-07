package io.agentresume.agent.api;

import io.agentresume.agent.config.AgentProperties;
import io.agentresume.agent.domain.DurabilityMode;
import io.agentresume.agent.downstream.DownstreamClient;
import io.agentresume.agent.downstream.NotificationDto;
import io.agentresume.agent.downstream.OrderDto;
import io.agentresume.agent.downstream.RefundDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api")
public class RunController {

    private final RunService runs;
    private final DownstreamClient downstream;
    private final AgentProperties properties;

    public RunController(RunService runs, DownstreamClient downstream, AgentProperties properties) {
        this.runs = runs;
        this.downstream = downstream;
        this.properties = properties;
    }

    @PostMapping("/runs")
    public ResponseEntity<StartRunResponse> start(@Valid @RequestBody StartRunRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(runs.start(request));
    }

    @PostMapping("/runs/{runId}/resume")
    public ResponseEntity<Void> resume(@PathVariable String runId) {
        runs.resume(runId);
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/runs/{runId}")
    public RunView view(@PathVariable String runId) {
        return runs.view(runId);
    }

    @GetMapping("/plan")
    public PlanResponse plan() {
        return new PlanResponse(
                runs.plan(),
                Arrays.stream(DurabilityMode.values()).map(Enum::name).toList(),
                properties.defaultDurability());
    }

    @GetMapping("/orders/{orderId}")
    public OrderDto order(@PathVariable String orderId) {
        return downstream.order(orderId);
    }

    @GetMapping("/refunds")
    public List<RefundDto> refunds() {
        return downstream.refunds();
    }

    @GetMapping("/notifications")
    public List<NotificationDto> notifications() {
        return downstream.notifications();
    }
}
