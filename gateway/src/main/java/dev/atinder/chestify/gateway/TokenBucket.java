package dev.atinder.chestify.gateway;

import java.util.function.LongSupplier;

/** Classic token bucket: holds up to {@code capacity} tokens, refilled continuously. */
public class TokenBucket {
    private final double capacity;
    private final double refillPerNano;
    private final LongSupplier nanoClock;
    private double tokens;
    private long last;

    public TokenBucket(int capacity, double refillPerMinute, LongSupplier nanoClock) {
        this.capacity = capacity;
        this.refillPerNano = refillPerMinute / 60e9;
        this.nanoClock = nanoClock;
        this.tokens = capacity;
        this.last = nanoClock.getAsLong();
    }

    /** Takes one token. Returns 0 if allowed, otherwise the seconds to wait for the next token. */
    public synchronized long tryAcquire() {
        long now = nanoClock.getAsLong();
        tokens = Math.min(capacity, tokens + (now - last) * refillPerNano);
        last = now;
        if (tokens >= 1) {
            tokens -= 1;
            return 0;
        }
        return (long) Math.ceil((1 - tokens) / refillPerNano / 1e9);
    }
}
