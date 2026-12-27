package com.condoride.api.platform.ratelimit;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.condoride.api.IntegrationTest;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Atomic fixed-window counters (technical design §20.4). */
@IntegrationTest
class RateLimiterTests {

	@Autowired
	RateLimiter limiter;

	@Autowired
	StringRedisTemplate redis;

	@Test
	void theFirstHitStartsTheWindowAndRetryAfterIsTheTimeLeft() {
		String key = "test:" + UUID.randomUUID();
		RateLimiter.Limit limit = new RateLimiter.Limit(2, Duration.ofSeconds(30));
		limiter.hit(key, limit);
		limiter.hit(key, limit);
		assertThat(redis.getExpire("rl:" + key, TimeUnit.MILLISECONDS)).isBetween(1L, 30_000L);

		assertThatThrownBy(() -> limiter.hit(key, limit)).isInstanceOfSatisfying(RateLimitedException.class,
				limited -> assertThat(limited.retryAfter()).isBetween(Duration.ofSeconds(29), Duration.ofSeconds(30)));
		// Hits over the limit do not extend the window.
		assertThat(redis.getExpire("rl:" + key, TimeUnit.MILLISECONDS)).isBetween(1L, 30_000L);
	}

	@Test
	void retryAfterRoundsUpToWholeSeconds() {
		String key = "test:" + UUID.randomUUID();
		RateLimiter.Limit limit = new RateLimiter.Limit(1, Duration.ofMillis(1500));
		limiter.hit(key, limit);
		assertThatThrownBy(() -> limiter.hit(key, limit)).isInstanceOfSatisfying(RateLimitedException.class,
				limited -> assertThat(limited.retryAfter()).isEqualTo(Duration.ofSeconds(2)));
	}

	@Test
	void aCounterLeftWithoutExpiryGetsOneAgain() {
		String key = "test:" + UUID.randomUUID();
		// What the old SETNX-then-INCR sequence could leave behind when the key expired in between.
		redis.opsForValue().set("rl:" + key, "7");
		assertThat(redis.getExpire("rl:" + key)).isEqualTo(-1L);

		RateLimiter.Limit limit = new RateLimiter.Limit(3, Duration.ofMinutes(10));
		assertThatThrownBy(() -> limiter.hit(key, limit)).isInstanceOfSatisfying(RateLimitedException.class,
				limited -> assertThat(limited.retryAfter()).isEqualTo(Duration.ofMinutes(10)));
		assertThat(redis.getExpire("rl:" + key, TimeUnit.SECONDS)).isBetween(590L, 600L);
	}

	@Test
	void theWindowEndsAndTheCounterStartsAgain() throws InterruptedException {
		String key = "test:" + UUID.randomUUID();
		RateLimiter.Limit limit = new RateLimiter.Limit(1, Duration.ofMillis(200));
		limiter.hit(key, limit);
		assertThatThrownBy(() -> limiter.hit(key, limit)).isInstanceOf(RateLimitedException.class);
		Thread.sleep(300);
		limiter.hit(key, limit);
		assertThat(redis.getExpire("rl:" + key, TimeUnit.MILLISECONDS)).isPositive();
	}

	@Test
	void withoutRedisRidesGoOnButNobodyGetsACode() {
		LettuceConnectionFactory nowhere = new LettuceConnectionFactory("127.0.0.1", 1);
		nowhere.afterPropertiesSet();
		nowhere.start();
		try {
			RateLimiter uncounted = new RateLimiter(new StringRedisTemplate(nowhere));
			RateLimiter.Limit limit = new RateLimiter.Limit(1, Duration.ofMinutes(1));
			uncounted.hit("test", limit);
			uncounted.hit("test", limit);
			uncounted.reset("test");
			assertThatThrownBy(() -> uncounted.hitOrRefuse("test", limit)).isInstanceOfSatisfying(ApiException.class,
					refused -> assertThat(refused.code()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
		}
		finally {
			nowhere.destroy();
		}
	}

}
