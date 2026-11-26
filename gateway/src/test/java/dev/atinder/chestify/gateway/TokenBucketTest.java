package dev.atinder.chestify.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class TokenBucketTest {
    @Test
    void allowsBurstThenBlocksThenRefills() {
        AtomicLong now = new AtomicLong();
        TokenBucket b = new TokenBucket(3, 60, now::get); // 1 token per second
        for (int i = 0; i < 3; i++) assertEquals(0, b.tryAcquire());
        assertTrue(b.tryAcquire() > 0);
        now.addAndGet(1_000_000_000L);
        assertEquals(0, b.tryAcquire());
        assertTrue(b.tryAcquire() > 0);
    }

    @Test
    void neverRefillsPastCapacity() {
        AtomicLong now = new AtomicLong();
        TokenBucket b = new TokenBucket(2, 60, now::get);
        now.addAndGet(3_600_000_000_000L);
        assertEquals(0, b.tryAcquire());
        assertEquals(0, b.tryAcquire());
        assertTrue(b.tryAcquire() > 0);
    }
}
