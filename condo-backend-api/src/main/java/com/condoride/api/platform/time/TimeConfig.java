package com.condoride.api.platform.time;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * All server-side time is UTC. Inject {@link Clock} instead of calling {@code Instant.now()} so tests can fix time.
 * Schedule definitions use local time in {@link #ADDIS_ABABA}; Ethiopian clock and calendar formatting is a
 * client concern (technical design §17, §21).
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfig {

	public static final ZoneId ADDIS_ABABA = ZoneId.of("Africa/Addis_Ababa");

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

}
