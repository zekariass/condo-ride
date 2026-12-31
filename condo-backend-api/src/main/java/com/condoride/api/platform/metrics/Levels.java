package com.condoride.api.platform.metrics;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Reads every {@link Level} in the background, so that the monitoring gets its answer at once even when the database does
 * not. A level that cannot be read has no value: an old one would look as if all were well.
 *
 * <p>Not a Quartz job: those run on one instance only, and they stop when the database does.
 */
@Component
class Levels {

	private static final Logger log = LoggerFactory.getLogger(Levels.class);

	private final List<Level> levels;

	private final MetricsProperties properties;

	private final Map<String, Double> values = new ConcurrentHashMap<>();

	private ScheduledExecutorService reader;

	Levels(List<Level> levels, MetricsProperties properties, MeterRegistry registry) {
		this.levels = levels;
		this.properties = properties;
		levels.forEach(level -> Gauge
			.builder(level.name(), values, known -> known.getOrDefault(level.name(), Double.NaN))
			.description(level.description())
			.register(registry));
	}

	@EventListener(ApplicationReadyEvent.class)
	synchronized void start() {
		Duration refresh = properties.refresh();
		if (!properties.on() || !refresh.isPositive() || reader != null) {
			return;
		}
		reader = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("levels").factory());
		reader.scheduleWithFixedDelay(this::read, 0, refresh.toMillis(), TimeUnit.MILLISECONDS);
	}

	@PreDestroy
	synchronized void stop() {
		if (reader != null) {
			reader.shutdownNow();
		}
	}

	void read() {
		for (Level level : levels) {
			try {
				values.put(level.name(), level.reading().get().doubleValue());
			}
			catch (RuntimeException ex) {
				if (values.remove(level.name()) != null) {
					// Once, not every few seconds. Never the message: it can quote data.
					log.warn("Could not read {} ({})", level.name(), ex.getClass().getSimpleName());
				}
			}
		}
	}

}
