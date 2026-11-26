# Chestify gateway

A small Spring Boot (MVC) API gateway in front of the FastAPI backend. It fronts the two HTTP endpoints, `POST /chat` and `POST /insights`, and passes the request body, `Content-Type` and `Authorization` header through. The upstream status, body and content type come back unchanged, including 4xx. `GET /health` returns the gateway's own status. Video checks run through Firestore, not HTTP, so they do not go through here.

## What each piece does and why

- **Auth.** Spring Security acts as an OAuth2 resource server and checks Firebase ID tokens: signature (Google's published keys), issuer `https://securetoken.google.com/<project>` and audience `<project>`. Rejecting bad tokens at the edge keeps junk traffic off the backend. The backend still verifies the token itself, because the header is forwarded. Stateless, CSRF off, CORS limited to the site and `localhost:3000`.
- **Rate limit.** One in-memory token bucket per user (JWT `sub`): burst 10, refilled at 10 per minute (`gateway.rate-limit.burst`, `gateway.rate-limit.per-minute`). Over the limit gives `429` with `Retry-After` and `{"detail": ...}`, the same shape FastAPI uses. Trade-off: state lives in one process, so it only works with a single instance (move to Redis when scaling out).
- **Circuit breaker.** Resilience4j, count-based window of 10 calls, opens at 50% failures, stays open 30 s. 5xx responses, timeouts and IO errors count as failures; 4xx do not. While open, calls get `503` without touching the backend. Trade-off: a burst of backend errors blocks everyone for 30 s, which is the point.
- **Retry.** Up to 3 attempts, 200 ms backoff doubling, only when the connection could not be established (refused, unknown host, connect timeout). Those requests never reached FastAPI, so repeating them is safe. 5xx and read timeouts are never retried: the backend may already have done the work, and a repeat would do it twice. Trade-off: a transient 5xx surfaces to the user instead of being hidden.
- **Timeouts.** Connect 3 s, read 90 s (chat with web search is slow). If the backend is unreachable the gateway answers `502`.
- **Tracing.** Micrometer Tracing with OpenTelemetry, sampling 100%. The outgoing request carries a W3C `traceparent` header and log lines include `traceId`/`spanId`. The backend logs the incoming `traceparent`, so one id links both logs. Spans are exported over OTLP only when `OTEL_EXPORTER_OTLP_ENDPOINT` is set.
- **Metrics.** `/actuator/health` and `/actuator/prometheus`. Both are unauthenticated so a scraper can reach them; keep the port on a private network or put access rules in front.

## Configuration

| Variable | Default | Meaning |
|---|---|---|
| `UPSTREAM_URL` | `http://localhost:8000` | FastAPI base URL |
| `FIREBASE_PROJECT_ID` | `datathon-db` | token issuer and audience |
| `PORT` | `8080` | listen port |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | unset | OTLP collector base URL, e.g. `http://localhost:4318`; export is off when unset |

## Run locally

Needs JDK 21 or newer.

```
cd gateway
./mvnw -B verify          # tests + JaCoCo report in target/site/jacoco
./mvnw spring-boot:run    # with the backend on :8000
```

Docker: `docker build -t chestify-gateway gateway` then `docker run -p 8080:8080 -e UPSTREAM_URL=... chestify-gateway`.

The frontend still calls FastAPI directly. It goes through the gateway once `NEXT_PUBLIC_API_URL` points at it.
