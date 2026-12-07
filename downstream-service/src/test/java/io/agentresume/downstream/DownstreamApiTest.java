package io.agentresume.downstream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DownstreamApiTest {

    private static final Path DATA_DIR;

    static {
        try {
            DATA_DIR = Files.createTempDirectory("downstream-api-test");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("downstream.data-dir", DATA_DIR::toString);
    }

    @Autowired
    MockMvc mvc;

    @Test
    void duplicateRefundIsReportedAsReplay() throws Exception {
        String body = """
                {"orderId":"ORDER-1001","amountCents":29900,"reason":"用户申请退款"}
                """;

        mvc.perform(post("/refunds").header("Idempotency-Key", "idem_api_1")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false));

        mvc.perform(post("/refunds").header("Idempotency-Key", "idem_api_1")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));

        mvc.perform(get("/refunds"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void missingIdempotencyKeyIsRejected() throws Exception {
        mvc.perform(post("/refunds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"ORDER-1001\",\"amountCents\":29900,\"reason\":\"r\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void conflictingPayloadIsRejected() throws Exception {
        mvc.perform(post("/refunds").header("Idempotency-Key", "idem_api_2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"ORDER-1001\",\"amountCents\":29900,\"reason\":\"r\"}"))
                .andExpect(status().isOk());

        mvc.perform(post("/refunds").header("Idempotency-Key", "idem_api_2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"ORDER-1001\",\"amountCents\":19900,\"reason\":\"r\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("idempotency_conflict"));
    }
}
