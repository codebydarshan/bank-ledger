package com.bankledger.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import io.github.bucket4j.TimeMeter;

import org.junit.jupiter.api.Test;

/** Uses a clock that moves only when told to, so the results never depend on the computer's speed. */
class RateLimiterTest {

    private static class TestClock implements TimeMeter {

        private volatile long nanos;

        void advance(Duration time) {
            nanos += time.toNanos();
        }

        @Override
        public long currentTimeNanos() {
            return nanos;
        }

        @Override
        public boolean isWallClockBased() {
            return false;
        }
    }

    private final TestClock clock = new TestClock();
    private final RateLimiter limiter = new RateLimiter(30, clock);

    @Test
    void allowsTheLimitThenRefuses() {
        assertThat(allowed("alice", 100)).isEqualTo(30);
        assertThat(limiter.secondsToWait("alice")).isEqualTo(2);
    }

    @Test
    void waitingAsLongAsToldIsEnough() {
        allowed("alice", 30);
        clock.advance(Duration.ofMillis(500));
        long seconds = limiter.secondsToWait("alice");
        assertThat(seconds).as("1.5 seconds, rounded up").isEqualTo(2);

        clock.advance(Duration.ofSeconds(seconds));
        assertThat(allowed("alice", 100)).isEqualTo(1);
    }

    @Test
    void neverSavesUpMoreThanTheLimit() {
        allowed("alice", 30);
        clock.advance(Duration.ofHours(1));
        assertThat(allowed("alice", 100)).isEqualTo(30);
    }

    @Test
    void usersDoNotShareALimit() {
        allowed("alice", 100);
        assertThat(allowed("bob", 100)).isEqualTo(30);
    }

    @Test
    void requestsAtTheSameTimeCannotGetMore() throws Exception {
        try (var threads = Executors.newFixedThreadPool(20)) {
            var tasks = Stream.generate(() -> (Callable<Long>) () -> limiter.secondsToWait("alice"))
                    .limit(1000).toList();
            int allowed = 0;
            for (Future<Long> result : threads.invokeAll(tasks)) {
                allowed += result.get() == 0 ? 1 : 0;
            }
            assertThat(allowed).isEqualTo(30);
        }
    }

    private int allowed(String user, int requests) {
        int allowed = 0;
        for (int i = 0; i < requests; i++) {
            allowed += limiter.secondsToWait(user) == 0 ? 1 : 0;
        }
        return allowed;
    }
}
