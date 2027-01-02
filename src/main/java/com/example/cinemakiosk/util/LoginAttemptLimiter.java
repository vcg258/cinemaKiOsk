package com.example.cinemakiosk.util;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * 비밀번호를 연속으로 틀린 아이디의 로그인을 잠시 막는다.
 * 다른 사람이 일부러 틀려 계정을 막을 수도 있으므로 잠금 시간은 짧게 둔다.
 */
@Component
public class LoginAttemptLimiter {
    private static final int MAX_FAIL_COUNT = 5;
    private static final int LOCK_SECONDS = 60;

    private record Attempt(int failCount, Instant lastFailedAt) {}

    private final Map<String, Attempt> attempts = new HashMap<>();
    private final Clock clock;

    public LoginAttemptLimiter() {
        this(Clock.systemUTC());
    }

    LoginAttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized boolean isLocked(String loginId) {
        removeExpired();
        Attempt attempt = attempts.get(loginId);
        return attempt != null && attempt.failCount() >= MAX_FAIL_COUNT;
    }

    public synchronized void recordFailure(String loginId) {
        removeExpired();
        Attempt attempt = attempts.get(loginId);
        attempts.put(loginId, new Attempt(attempt == null ? 1 : attempt.failCount() + 1, clock.instant()));
    }

    public synchronized void recordSuccess(String loginId) {
        attempts.remove(loginId);
    }

    // 마지막으로 틀린 지 잠금 시간이 지난 기록은 지움
    private void removeExpired() {
        Instant limit = clock.instant().minusSeconds(LOCK_SECONDS);
        attempts.values().removeIf(attempt -> !attempt.lastFailedAt().isAfter(limit));
    }
}
