package dev.atinder.chestify.gateway;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

@Configuration
class ResilienceConfig {

    // The auto-configured builder carries the tracing customizer, so requests get a traceparent header.
    @Bean
    RestClient upstream(RestClient.Builder builder, @Value("${upstream.url}") String url) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(90)); // chat with web search is slow
        return builder.baseUrl(url).requestFactory(factory).build();
    }

    /** 5xx responses and timeouts/IO errors count as failures; 4xx is the caller's problem, not the upstream's. */
    @Bean
    CircuitBreaker upstreamBreaker() {
        return CircuitBreaker.of("upstream", CircuitBreakerConfig.custom()
                .slidingWindowSize(10).minimumNumberOfCalls(10).failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .recordExceptions(ResourceAccessException.class)
                .recordResult(r -> r instanceof ResponseEntity<?> e && e.getStatusCode().is5xxServerError())
                .build());
    }

    /**
     * Retry only when the connection was never established, so the request cannot have reached FastAPI.
     * Never on 5xx or read timeouts: the upstream may already have spent a Gemini call.
     */
    @Bean
    Retry upstreamRetry(@Value("${gateway.retry.wait-ms:200}") long waitMs) {
        return Retry.of("upstream", RetryConfig.custom()
                .maxAttempts(3)
                .intervalFunction(IntervalFunction.ofExponentialBackoff(waitMs, 2))
                .retryOnException(ResilienceConfig::neverConnected)
                .build());
    }

    static boolean neverConnected(Throwable t) {
        for (; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof UnknownHostException
                    || t instanceof HttpConnectTimeoutException) {
                return true;
            }
        }
        return false;
    }
}
