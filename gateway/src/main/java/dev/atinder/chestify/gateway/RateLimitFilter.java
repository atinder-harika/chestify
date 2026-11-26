package dev.atinder.chestify.gateway;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** One token bucket per Firebase user (JWT subject). Runs after authentication; not a bean on purpose. */
class RateLimitFilter extends OncePerRequestFilter {
    // shortcut: in-memory, one instance only; move to Redis when the gateway scales out
    private final Map<String, TokenBucket> buckets = new ConcurrentHashMap<>();
    private final int burst;
    private final double perMinute;

    RateLimitFilter(int burst, double perMinute) {
        this.burst = burst;
        this.perMinute = perMinute;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth instanceof AnonymousAuthenticationToken) {
            chain.doFilter(req, res);
            return;
        }
        long wait = buckets.computeIfAbsent(auth.getName(), k -> new TokenBucket(burst, perMinute, System::nanoTime))
                .tryAcquire();
        if (wait == 0) {
            chain.doFilter(req, res);
            return;
        }
        res.setStatus(429);
        res.setHeader("Retry-After", String.valueOf(wait));
        res.setContentType("application/json");
        res.getWriter().write("{\"detail\": \"Too many requests, try again in " + wait + " seconds.\"}");
    }
}
