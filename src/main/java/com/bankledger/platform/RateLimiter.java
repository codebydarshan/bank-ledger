package com.bankledger.platform;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;

/**
 * Gives each user a bucket of tokens. A request takes one token, and the bucket refills steadily
 * over a minute. The buckets live in memory, so a restart fills them again.
 */
class RateLimiter {

    private final int perMinute;
    private final TimeMeter clock;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    RateLimiter(int perMinute, TimeMeter clock) {
        this.perMinute = perMinute;
        this.clock = clock;
    }

    /** Takes one token. Returns 0 if there was one, or else the whole seconds until the next. */
    long secondsToWait(String user) {
        var result = buckets.computeIfAbsent(user, u -> newBucket()).tryConsumeAndReturnRemaining(1);
        // Rounded up, so a caller who waits this long really gets a token.
        return result.isConsumed() ? 0
                : Math.ceilDiv(result.getNanosToWaitForRefill(), Duration.ofSeconds(1).toNanos());
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(perMinute).refillGreedy(perMinute, Duration.ofMinutes(1)))
                .withCustomTimePrecision(clock)
                .build();
    }
}
