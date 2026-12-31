package com.ticketia.backend.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

/**
 * Testa a contagem de requisições por chave e janela de tempo.
 */
class RequestLimiterTests {

    /**
     * Garante que cada chave tem o próprio limite, liberado ao fim da janela ou ao zerar a contagem.
     */
    @Test
    void blocksEachKeyUntilItsWindowEndsOrIsReset() {
        var start = Instant.parse("2026-01-01T00:00:00Z");
        var clock = mock(Clock.class);
        when(clock.instant()).thenReturn(start);
        var limiter = new RequestLimiter(2, Duration.ofMinutes(1), clock);

        assertThat(limiter.acquire("a")).isZero();
        assertThat(limiter.acquire("a")).isZero();
        when(clock.instant()).thenReturn(start.plusSeconds(20));
        assertThat(limiter.acquire("a")).isEqualTo(Duration.ofSeconds(40));
        assertThat(limiter.acquire("b")).isZero();

        when(clock.instant()).thenReturn(start.plusSeconds(60));
        assertThat(limiter.acquire("a")).isZero();
        assertThat(limiter.acquire("a")).isZero();
        assertThat(limiter.acquire("a")).isPositive();
        limiter.reset("a");
        assertThat(limiter.acquire("a")).isZero();
    }
}
