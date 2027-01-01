package com.ticketflow.assistant.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RateLimiterTest {
    private static final Instant START = Instant.parse("2027-01-04T10:00:00Z");
    private final Clock clock = mock(Clock.class);
    private final RateLimiter limiter = new RateLimiter(2, clock);

    @BeforeEach
    void twoQuestions() {
        when(clock.instant()).thenReturn(START);
        limiter.check("salma");
        limiter.check("salma");
    }

    @Test
    void refusesTheNextQuestionWithoutBlockingOthers() {
        assertThatThrownBy(() -> limiter.check("salma")).isInstanceOf(TooManyRequestsException.class);
        assertThatCode(() -> limiter.check("youssef")).doesNotThrowAnyException();
    }

    @Test
    void acceptsAgainAfterOneMinuteAndRefusalsDoNotExtendTheWait() {
        when(clock.instant()).thenReturn(START.plusSeconds(59));
        assertThatThrownBy(() -> limiter.check("salma")).isInstanceOf(TooManyRequestsException.class);
        when(clock.instant()).thenReturn(START.plusSeconds(60));
        assertThatCode(() -> limiter.check("salma")).doesNotThrowAnyException();
    }
}
