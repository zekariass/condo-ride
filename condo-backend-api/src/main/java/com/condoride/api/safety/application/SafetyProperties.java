package com.condoride.api.safety.application;

import java.time.Duration;
import java.util.List;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Sharing trips and calls for help ({@code condoride.safety}, technical design §15.1).
 *
 * @param shareBaseUrl of {@code condo-website}, without a slash at the end; links are {@code …/t/{token}}
 * @param linkGrace a link ends this long after the planned end of the trip, whatever happens
 * @param linksPerTrip links of one booking that work at the same time
 * @param viewsPerAddress how often one address may open shared trips; many phones share one in a mobile network
 * @param locationsPerUser the phone of somebody who called for help sends its position this often at most
 * @param deskPhones E.164, told by SMS about every call for help, besides the console; empty: the console only
 * @param deliverAtOnce right after the call; otherwise only the job sends
 * @param lease how long one instance may take to send one SMS, before another may try
 * @param retryAfter the pauses between the attempts: one attempt more than there are pauses
 * @param linkRetention of links that ended; {@code textRetention} of the numbers of trusted contacts
 */
@Validated
@ConfigurationProperties("condoride.safety")
public record SafetyProperties(@NotNull @Pattern(regexp = "https?://.*[^/]") String shareBaseUrl,
		@NotNull Duration linkGrace, @Min(1) int linksPerTrip, @NotNull Limit viewsPerAddress,
		@NotNull Limit locationsPerUser, List<@Pattern(regexp = "\\+251[79][0-9]{8}") String> deskPhones,
		boolean deliverAtOnce, @NotNull Duration lease, @NotEmpty List<Duration> retryAfter,
		@NotNull Duration linkRetention, @NotNull Duration textRetention) {

	public SafetyProperties {
		deskPhones = deskPhones == null ? List.of() : deskPhones.stream().filter(phone -> !phone.isBlank()).toList();
	}

	String link(String token) {
		return shareBaseUrl + "/t/" + token;
	}

	int maxAttempts() {
		return retryAfter.size() + 1;
	}

	/** Never prints phone numbers. */
	@Override
	public String toString() {
		return "SafetyProperties[shareBaseUrl=" + shareBaseUrl + "]";
	}

}
