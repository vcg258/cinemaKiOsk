package com.example.cinemakiosk.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoginAttemptLimiterTest {
    private final Clock clock = mock(Clock.class);
    private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);
    private final Instant start = Instant.parse("2027-01-01T00:00:00Z");

    @Test
    @DisplayName("5번 틀리면 그 아이디만 잠기고 1분 뒤 풀린다")
    void locksForOneMinute() {
        when(clock.instant()).thenReturn(start);
        for (int i = 0; i < 4; i++) limiter.recordFailure("staff");
        assertThat(limiter.isLocked("staff")).isFalse();

        limiter.recordFailure("staff");
        assertThat(limiter.isLocked("staff")).isTrue();
        assertThat(limiter.isLocked("master")).isFalse();

        when(clock.instant()).thenReturn(start.plusSeconds(60));
        assertThat(limiter.isLocked("staff")).isFalse();
    }

    @Test
    @DisplayName("로그인에 성공하면 실패 횟수를 지운다")
    void resetsOnSuccess() {
        when(clock.instant()).thenReturn(start);
        for (int i = 0; i < 4; i++) limiter.recordFailure("staff");
        limiter.recordSuccess("staff");
        limiter.recordFailure("staff");
        assertThat(limiter.isLocked("staff")).isFalse();
    }
}
