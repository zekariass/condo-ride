package com.condoride.api;

import java.util.Set;

import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * Clears every rate-limit counter ({@code rl:*}) before each integration test. All MockMvc requests come from the
 * same address and share one Redis, so without this the per-IP and global limits would add up across the suite.
 */
public class RateLimitIsolation implements BeforeEachCallback {

	@Override
	public void beforeEach(ExtensionContext context) {
		StringRedisTemplate redis = SpringExtension.getApplicationContext(context).getBean(StringRedisTemplate.class);
		Set<String> keys = redis.keys("rl:*");
		if (keys != null && !keys.isEmpty()) {
			redis.delete(keys);
		}
	}

}
