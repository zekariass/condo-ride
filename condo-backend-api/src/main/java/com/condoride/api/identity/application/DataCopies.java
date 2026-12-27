package com.condoride.api.identity.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.identity.domain.User;
import com.condoride.api.identity.infrastructure.UserStore;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** A person's own data as a page to keep (technical design §20.3). Made when asked for and stored nowhere. */
@Service
public class DataCopies {

	private static final Logger log = LoggerFactory.getLogger(DataCopies.class);

	private final IdentityProperties properties;

	private final UserStore users;

	private final List<PersonalData> modules;

	private final RateLimiter rateLimiter;

	private final MessageSource messages;

	private final Clock clock;

	DataCopies(IdentityProperties properties, UserStore users, List<PersonalData> modules, RateLimiter rateLimiter,
			MessageSource messages, Clock clock) {
		this.properties = properties;
		this.users = users;
		this.modules = modules;
		this.rateLimiter = rateLimiter;
		this.messages = messages;
		this.clock = clock;
	}

	/** One moment in time over all modules. */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Page make(UUID userId) {
		rateLimiter.hit("data-copy:" + userId, properties.rateLimits().dataCopiesPerUser());
		User user = users.findById(userId)
			.filter(found -> found.status().maySignIn())
			.orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_DISABLED));
		DataCopy copy = new DataCopy(messages, user.preferredLanguage());
		modules.forEach(module -> module.copyTo(userId, copy));
		log.info("User {} got a copy of their data", userId);
		var now = clock.instant();
		return new Page("condo-ride-" + LocalDate.ofInstant(now, TimeConfig.ADDIS_ABABA) + ".html", copy.html(now));
	}

	public record Page(String fileName, String html) {

		/** Never print what it says. */
		@Override
		public String toString() {
			return "Page[" + fileName + "]";
		}

	}

}
