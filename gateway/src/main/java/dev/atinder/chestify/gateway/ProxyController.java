package dev.atinder.chestify.gateway;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

@RestController
class ProxyController {
    private final RestClient upstream;
    private final CircuitBreaker breaker;
    private final Retry retry;

    ProxyController(RestClient upstream, CircuitBreaker upstreamBreaker, Retry upstreamRetry) {
        this.upstream = upstream;
        this.breaker = upstreamBreaker;
        this.retry = upstreamRetry;
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "UP", "service", "chestify-gateway");
    }

    @PostMapping({"/chat", "/insights"})
    ResponseEntity<byte[]> proxy(HttpServletRequest req,
                                 @RequestBody(required = false) byte[] body,
                                 @RequestHeader(HttpHeaders.AUTHORIZATION) String auth,
                                 @RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) String type) {
        // The retry sits inside the breaker, so one gateway call is one breaker outcome.
        ResponseEntity<byte[]> res = breaker.executeSupplier(() -> retry.executeSupplier(() -> upstream.post()
                .uri(req.getRequestURI())
                .headers(h -> {
                    h.set(HttpHeaders.AUTHORIZATION, auth);
                    if (type != null) h.set(HttpHeaders.CONTENT_TYPE, type);
                })
                .body(body == null ? new byte[0] : body)
                .retrieve()
                .onStatus(s -> true, (rq, rs) -> { }) // hand every status back, including 4xx/5xx
                .toEntity(byte[].class)));
        ResponseEntity.BodyBuilder out = ResponseEntity.status(res.getStatusCode());
        if (res.getHeaders().getContentType() != null) out.contentType(res.getHeaders().getContentType());
        return out.body(res.getBody());
    }

    @ExceptionHandler(CallNotPermittedException.class)
    ResponseEntity<Map<String, String>> open() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("detail", "Chestify is busy, try again in a minute."));
    }

    @ExceptionHandler(ResourceAccessException.class)
    ResponseEntity<Map<String, String>> unreachable() {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("detail", "Chestify backend is unreachable, try again shortly."));
    }
}
