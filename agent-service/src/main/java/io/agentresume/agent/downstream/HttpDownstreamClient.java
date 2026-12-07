package io.agentresume.agent.downstream;

import io.agentresume.agent.config.AgentProperties;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;

@Component
public class HttpDownstreamClient implements DownstreamClient {

    private final RestClient client;

    public HttpDownstreamClient(RestClient.Builder builder, AgentProperties properties) {
        this.client = builder.baseUrl(properties.downstreamUrl()).build();
    }

    @Override
    public OrderDto order(String orderId) {
        return call(() -> client.get().uri("/orders/{id}", orderId)
                .retrieve().body(OrderDto.class), "order");
    }

    @Override
    public RefundDto refund(String orderId, long amountCents, String reason, String idempotencyKey) {
        return call(() -> client.post().uri("/refunds")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new RefundPayload(orderId, amountCents, reason))
                .retrieve().body(RefundDto.class), "refund");
    }

    @Override
    public NotificationDto notify(String user, String message, String idempotencyKey) {
        return call(() -> client.post().uri("/notifications")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new NotificationPayload(user, message))
                .retrieve().body(NotificationDto.class), "notification");
    }

    @Override
    public List<RefundDto> refunds() {
        return call(() -> client.get().uri("/refunds")
                .retrieve().body(new ParameterizedTypeReference<List<RefundDto>>() {
                }), "refund list");
    }

    @Override
    public List<NotificationDto> notifications() {
        return call(() -> client.get().uri("/notifications")
                .retrieve().body(new ParameterizedTypeReference<List<NotificationDto>>() {
                }), "notification list");
    }

    private <T> T call(java.util.function.Supplier<T> action, String operation) {
        try {
            T result = action.get();
            if (result == null) {
                throw new DownstreamException("empty response for " + operation, null);
            }
            return result;
        } catch (DownstreamException e) {
            throw e;
        } catch (Exception e) {
            throw new DownstreamException("downstream " + operation + " failed: " + e.getMessage(), e);
        }
    }

    private record RefundPayload(String orderId, long amountCents, String reason) {
    }

    private record NotificationPayload(String user, String message) {
    }
}
