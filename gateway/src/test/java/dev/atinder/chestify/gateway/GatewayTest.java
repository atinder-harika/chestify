package dev.atinder.chestify.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {"gateway.rate-limit.burst=1000", "management.otlp.tracing.export.enabled=false"})
@AutoConfigureMockMvc
@AutoConfigureObservability
class GatewayTest {
    static FakeUpstream upstream;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        upstream = new FakeUpstream();
        r.add("upstream.url", upstream::url);
    }

    @Autowired MockMvc mvc;
    @Autowired CircuitBreaker breaker;
    // Stands in for the real key check: the token string is the user id.
    @MockitoBean JwtDecoder decoder;

    @BeforeEach
    void reset() {
        upstream.reset();
        breaker.reset();
        when(decoder.decode(anyString())).thenAnswer(i -> Jwt.withTokenValue(i.getArgument(0))
                .header("alg", "none").subject(i.getArgument(0)).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).build());
    }

    ResultActions chat(String user) throws Exception {
        return mvc.perform(post("/chat").header("Authorization", "Bearer " + user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hello\"}"));
    }

    @Test
    void proxiesBodyHeadersAndResponse() throws Exception {
        chat("alice").andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/json"))
                .andExpect(content().json("{\"reply\":\"hi\"}"));
        assertEquals("{\"message\":\"hello\"}", upstream.lastBody);
        assertEquals("Bearer alice", upstream.lastHeaders.get("authorization"));
        assertTrue(upstream.lastHeaders.get("content-type").startsWith("application/json"));
    }

    @Test
    void passesThroughUpstream4xx() throws Exception {
        upstream.status = 401;
        chat("alice").andExpect(status().isUnauthorized());
        upstream.status = 429;
        chat("alice").andExpect(status().isTooManyRequests());
    }

    @Test
    void rejectsMissingToken() throws Exception {
        mvc.perform(post("/chat").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        assertEquals(0, upstream.requests.get());
    }

    @Test
    void healthIsOpen() throws Exception {
        mvc.perform(get("/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void upstream500IsNotRetried() throws Exception {
        upstream.status = 500;
        chat("alice").andExpect(status().isInternalServerError());
        assertEquals(1, upstream.requests.get());
    }

    @Test
    void failuresOpenBreakerAndNextCallSkipsUpstream() throws Exception {
        upstream.status = 500;
        for (int i = 0; i < 10; i++) chat("alice").andExpect(status().isInternalServerError());
        chat("alice").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("Chestify is busy, try again in a minute."));
        assertEquals(10, upstream.requests.get());
    }

    @Test
    void client4xxDoesNotOpenBreaker() throws Exception {
        upstream.status = 400;
        for (int i = 0; i < 12; i++) chat("alice").andExpect(status().isBadRequest());
        assertEquals(12, upstream.requests.get());
    }

    @Test
    void forwardsTraceparent() throws Exception {
        chat("alice").andExpect(status().isOk());
        String tp = upstream.lastHeaders.get("traceparent");
        assertTrue(tp != null && tp.matches("00-[0-9a-f]{32}-[0-9a-f]{16}-0[01]"), "traceparent was " + tp);
    }
}
