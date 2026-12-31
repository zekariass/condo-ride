package com.condoride.api.identity.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.identity.domain.User;
import com.condoride.api.identity.domain.User.Status;
import com.condoride.api.identity.infrastructure.ClosureStore;
import com.condoride.api.identity.infrastructure.DeviceStore;
import com.condoride.api.identity.infrastructure.OtpChallengeStore;
import com.condoride.api.identity.infrastructure.RefreshTokenStore;
import com.condoride.api.identity.infrastructure.UserStore;
import com.condoride.api.notification.application.SmsSender;
import com.condoride.api.notification.application.SmsSender.SmsNotSentException;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.privacy.OpenBusiness;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.identity.tables.records.AccountClosuresRecord;
import io.swagger.v3.oas.annotations.media.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Leaving Condo Ride (technical design §20.3). The account is closed at once and nobody can use it; signing in within
 * the time to change one's mind brings it back ({@link PhoneSignIn}). After that every module deletes what it knows about
 * the person ({@link PersonalData}), and the phone number is free for a new account.
 */
@Service
public class AccountClosures {

	private static final Logger log = LoggerFactory.getLogger(AccountClosures.class);

	private final IdentityProperties properties;

	private final ClosureStore closures;

	private final UserStore users;

	private final RefreshTokenStore refreshTokens;

	private final DeviceStore devices;

	private final OtpChallengeStore challenges;

	private final List<PersonalData> modules;

	private final SmsSender sms;

	private final MessageSource messages;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Tally tally;

	AccountClosures(IdentityProperties properties, ClosureStore closures, UserStore users,
			RefreshTokenStore refreshTokens, DeviceStore devices, OtpChallengeStore challenges, List<PersonalData> modules,
			SmsSender sms, MessageSource messages, TransactionTemplate tx, Clock clock, Tally tally) {
		this.properties = properties;
		this.closures = closures;
		this.users = users;
		this.refreshTokens = refreshTokens;
		this.devices = devices;
		this.challenges = challenges;
		this.modules = modules;
		this.sms = sms;
		this.messages = messages;
		this.tx = tx;
		this.clock = clock;
		this.tally = tally;
		tally.startAtZero(SmsSender.TALLY, "kind", "account", "outcome", "accepted");
		tally.startAtZero(SmsSender.TALLY, "kind", "account", "outcome", "failed");
	}

	/** What the person should know before deciding. */
	@Transactional(readOnly = true)
	public Consequences consequences(UUID userId) {
		return new Consequences(openBusiness(userId), lostWithAccount(userId), daysToChangeMind());
	}

	/** Closes the account and ends all its sessions. Asking again gives the same answer. */
	public Closed close(UUID userId) {
		Outcome outcome = tx.execute(status -> closeInTransaction(userId));
		if (outcome.closedNow()) {
			tell(outcome.user());
		}
		return new Closed(outcome.eraseAfter());
	}

	private Outcome closeInTransaction(UUID userId) {
		User user = users.lock(userId).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
		AccountClosuresRecord open = closures.open(userId).orElse(null);
		if (open != null && user.status() == Status.CLOSED) {
			return new Outcome(user, open.getEraseAfter(), false);
		}
		if (!user.status().maySignIn()) {
			throw new ApiException(ErrorCode.ACCOUNT_DISABLED);
		}
		Set<OpenBusiness> business = openBusiness(userId);
		if (!business.isEmpty()) {
			throw new ApiException(ErrorCode.ACCOUNT_IN_USE, null, new Object[0], Map.of("open", business));
		}
		Instant now = now();
		Instant eraseAfter = now.plus(properties.timeToChangeMind());
		closures.insert(userId, user.status(), now, eraseAfter);
		users.setStatus(userId, Status.CLOSED);
		modules.forEach(module -> module.closing(userId, now));
		refreshTokens.revokeAll(userId, now);
		devices.removeTokens(userId);
		log.info("User {} closed the account; it will be erased after {}", userId, eraseAfter);
		return new Outcome(user, eraseAfter, true);
	}

	/** Also for the case that somebody else had the phone in their hands. Not worth keeping the account for if it fails. */
	private void tell(User user) {
		try {
			sms.sendText(user.phoneE164(), messages.getMessage("sms.account.closed", new Object[] { daysToChangeMind() },
					Locale.forLanguageTag(user.preferredLanguage())));
			tally.count(SmsSender.TALLY, "kind", "account", "outcome", "accepted");
		}
		catch (SmsNotSentException ex) {
			tally.count(SmsSender.TALLY, "kind", "account", "outcome", "failed");
			log.warn("User {} was not told by SMS that the account is closed: {}", user.id(), ex.errorCode());
		}
	}

	/** Every account whose time is over, each on its own: one that fails does not keep the others, and is tried again. */
	public void eraseDue() {
		for (UUID userId : closures.due(now())) {
			try {
				String phone = tx.execute(status -> erase(userId));
				if (phone != null) {
					// On its own: signing in locks a code before the account, so doing it above could end in a deadlock.
					tx.executeWithoutResult(status -> challenges.deleteOf(phone));
				}
			}
			catch (RuntimeException ex) {
				log.error("Account {} was not erased; it will be tried again", userId, ex);
			}
		}
	}

	/** @return the phone number the account had, {@code null} if it was not erased */
	private String erase(UUID userId) {
		User user = users.lock(userId).orElseThrow();
		Instant now = now();
		AccountClosuresRecord closure = closures.open(userId).orElse(null);
		if (closure == null || user.status() != Status.CLOSED || closure.getEraseAfter().isAfter(now)) {
			return null;
		}
		Set<OpenBusiness> business = openBusiness(userId);
		if (!business.isEmpty()) {
			// A refund or a correction by staff after the closing, for example.
			log.warn("Closed account {} cannot be erased yet: {}", userId, business);
			return null;
		}
		modules.forEach(module -> module.erase(userId, now));
		refreshTokens.deleteOf(userId);
		devices.deleteOf(userId);
		users.erase(userId);
		closures.erased(closure.getId(), now);
		log.info("Account {} was erased", userId);
		return user.phoneE164();
	}

	private Set<OpenBusiness> openBusiness(UUID userId) {
		Set<OpenBusiness> open = EnumSet.noneOf(OpenBusiness.class);
		modules.stream().map(module -> module.openBusiness(userId)).forEach(open::addAll);
		return open;
	}

	private Money lostWithAccount(UUID userId) {
		return Money.etb(modules.stream().mapToLong(module -> module.lostWithAccount(userId).amountMinor()).sum());
	}

	private long daysToChangeMind() {
		return properties.timeToChangeMind().toDays();
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	/**
	 * @param open what has to be finished first; empty if the account can be deleted now
	 * @param creditLost ride credit that ends with the account
	 */
	@Schema(name = "AccountDeletion")
	public record Consequences(Collection<OpenBusiness> open, Money creditLost, long daysToChangeMind) {
	}

	/** @param eraseAfter signing in before then keeps the account */
	@Schema(name = "AccountClosed")
	public record Closed(Instant eraseAfter) {
	}

	private record Outcome(User user, Instant eraseAfter, boolean closedNow) {
	}

}
