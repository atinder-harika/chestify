package dev.atinder.chestify.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {"gateway.rate-limit.burst=2", "gateway.rate-limit.per-minute=1"})
@AutoConfigureMockMvc
class RateLimitTest {
    static FakeUpstream upstream;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        upstream = new FakeUpstream();
        r.add("upstream.url", upstream::url);
    }

    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder decoder;

    @BeforeEach
    void stubDecoder() {
        when(decoder.decode(anyString())).thenAnswer(i -> Jwt.withTokenValue(i.getArgument(0))
                .header("alg", "none").subject(i.getArgument(0)).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).build());
    }

    ResultActions call(String user) throws Exception {
        return mvc.perform(post("/insights").header("Authorization", "Bearer " + user));
    }

    @Test
    void limitsPerUserOnly() throws Exception {
        call("alice").andExpect(status().isOk());
        call("alice").andExpect(status().isOk());
        call("alice").andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.detail").exists());
        call("bob").andExpect(status().isOk());
        assertEquals(3, upstream.requests.get()); // the limited call never reached upstream
    }
}
