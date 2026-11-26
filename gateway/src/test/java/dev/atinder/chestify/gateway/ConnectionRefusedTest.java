package dev.atinder.chestify.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.resilience4j.retry.Retry;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"gateway.retry.wait-ms=10", "management.otlp.tracing.export.enabled=false"})
@AutoConfigureMockMvc
class ConnectionRefusedTest {
    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort(); // free now, nothing listens once closed
        }
        r.add("upstream.url", () -> "http://localhost:" + port);
    }

    @Autowired MockMvc mvc;
    @Autowired Retry retry;
    @MockitoBean JwtDecoder decoder;

    @Test
    void retriesTwiceThenFails() throws Exception {
        when(decoder.decode(anyString())).thenReturn(Jwt.withTokenValue("t").header("alg", "none")
                .subject("alice").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build());
        AtomicInteger retries = new AtomicInteger();
        retry.getEventPublisher().onRetry(e -> retries.incrementAndGet());
        mvc.perform(post("/chat").header("Authorization", "Bearer t")).andExpect(status().isBadGateway());
        assertEquals(2, retries.get()); // 3 attempts in total
    }
}
