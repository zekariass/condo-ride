package com.condoride.api.identity.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.identity.domain.PhoneNumbers;
import com.condoride.api.identity.infrastructure.AccountDirectoryStore;
import com.condoride.api.identity.infrastructure.ConsentStore;
import com.condoride.api.platform.logging.Redact;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** What other modules may know about accounts: names, masked phone numbers and the DRIVER role. */
@Service
public class AccountDirectory {

	static final int MIN_PHONE_DIGITS = 4;

	/** In place of a phone number; only staff see it. */
	private static final String DELETED = "account deleted";

	private static final String TRUSTED_CONTACT_SHARING = "TRUSTED_CONTACT_SHARING";

	/** 0911234567 */
	private static final int NATIONAL_DIGITS = 10;

	private final AccountDirectoryStore store;

	private final ConsentStore consents;

	private final Clock clock;

	AccountDirectory(AccountDirectoryStore store, ConsentStore consents, Clock clock) {
		this.store = store;
		this.consents = consents;
		this.clock = clock;
	}

	/** Contacts by user id; unknown ids are left out. */
	public Map<UUID, Contact> contacts(Collection<UUID> userIds) {
		return store.users(userIds, row -> new Contact(row.firstName(), row.lastName(), masked(row.phoneE164())));
	}

	/**
	 * Like {@link #contacts}, with the full phone number: for a message to somebody the user chose, and for the safety
	 * desk. Whoever shows it to staff records that in the audit log.
	 */
	public Map<UUID, Reachable> reachable(Collection<UUID> userIds) {
		return store.users(userIds, row -> new Reachable(row.firstName(), row.lastName(), row.phoneE164()));
	}

	/** E.164 of an Ethiopian mobile number typed in any usual form; empty for anything else. */
	public Optional<String> mobileNumber(String typed) {
		return PhoneNumbers.normalise(typed);
	}

	/** The user agreed that the people they chose are told where they are when they call for help. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void trustedContactSharing(UUID userId, String documentVersion) {
		consents.grant(userId, TRUSTED_CONTACT_SHARING, documentVersion, clock.instant());
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void withdrawTrustedContactSharing(UUID userId) {
		consents.withdraw(userId, TRUSTED_CONTACT_SHARING, clock.instant());
	}

	/** The account with this phone number, typed in any usual Ethiopian form. */
	public Optional<UUID> findByPhone(String typed) {
		return PhoneNumbers.normalise(typed).flatMap(store::userIdByPhone);
	}

	/**
	 * Accounts whose number ends with these digits.
	 *
	 * @param typed any part from the end, at least {@value #MIN_PHONE_DIGITS} digits; a leading 0 is left out
	 * @return empty when {@code typed} holds anything but digits, spaces, dashes and a plus sign, or too few digits
	 */
	public Set<UUID> findByPhoneEnding(String typed) {
		if (!typed.matches("[0-9 +-]+")) {
			return Set.of();
		}
		String digits = typed.replaceAll("[^0-9]", "");
		if (digits.length() == NATIONAL_DIGITS && digits.startsWith("0")) {
			digits = digits.substring(1);
		}
		return digits.length() < MIN_PHONE_DIGITS ? Set.of() : store.userIdsByPhoneEnding(digits);
	}

	/** Empty for an unknown account. */
	public Optional<Instant> signedUpAt(UUID userId) {
		return store.createdAt(userId);
	}

	/** Both have signed in on the same phone at some time. */
	public boolean shareDevice(UUID one, UUID other) {
		return store.shareDevice(one, other);
	}

	/** Full names by staff id; unknown ids are left out. */
	public Map<UUID, String> staffNames(Collection<UUID> staffIds) {
		return store.staffNames(staffIds);
	}

	/** Grants the DRIVER role; repeating it changes nothing. The driver module calls it on approval. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void grantDriverRole(UUID userId) {
		store.grantDriverRole(userId, clock.instant());
	}

	private static String masked(String phoneE164) {
		return phoneE164 == null ? DELETED : Redact.phone(phoneE164);
	}

	/** Of somebody whose account was deleted the {@code phoneMasked} says so, and there are no names. */
	public record Contact(String firstName, String lastName, String phoneMasked) {
	}

	/** Never print the phone number. It is {@code null} when the account was deleted. */
	public record Reachable(String firstName, String lastName, String phoneE164) {

		/** Empty when the account has no name yet. */
		public String fullName() {
			return Stream.of(firstName, lastName).filter(Objects::nonNull).collect(Collectors.joining(" "));
		}

		public String phoneMasked() {
			return masked(phoneE164);
		}

		@Override
		public String toString() {
			return "Reachable[]";
		}

	}

}
