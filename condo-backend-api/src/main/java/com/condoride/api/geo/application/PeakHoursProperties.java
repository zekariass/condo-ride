package com.condoride.api.geo.application;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * {@code condoride.peak-hours}.
 *
 * @param usual the peak hours of every route that has none of its own (product requirements §10.8)
 */
@Validated
@ConfigurationProperties("condoride.peak-hours")
public record PeakHoursProperties(@NotNull List<@Valid Usual> usual) {

	/**
	 * @param weekdays ISO weekdays, Monday = 1
	 * @param start {@code HH:mm} in Addis Ababa, like {@code end}
	 */
	public record Usual(@NotEmpty List<@NotNull @Min(1) @Max(7) Integer> weekdays,
			@NotNull @Pattern(regexp = GeoCommands.HH_MM) String start,
			@NotNull @Pattern(regexp = GeoCommands.HH_MM) String end) {
	}

}
