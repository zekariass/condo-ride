package com.condoride.api.identity.application;

import java.time.Clock;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.identity.domain.PhoneNumbers;
import com.condoride.api.identity.infrastructure.AccountDirectoryStore;
import com.condoride.api.platform.logging.Redact;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** What other modules may know about accounts: names, masked phone numbers and the DRIVER role. */
@Service
public class AccountDirectory {

	static final int MIN_PHONE_DIGITS = 4;

	/** 0911234567 */
	private static final int NATIONAL_DIGITS = 10;

	private final AccountDirectoryStore store;

	private final Clock clock;

	AccountDirectory(AccountDirectoryStore store, Clock clock) {
		this.store = store;
		this.clock = clock;
	}

	/** Contacts by user id; unknown ids are left out. */
	public Map<UUID, Contact> contacts(Collection<UUID> userIds) {
		return store.users(userIds, row -> new Contact(row.firstName(), row.lastName(), Redact.phone(row.phoneE164())));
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

	/** Full names by staff id; unknown ids are left out. */
	public Map<UUID, String> staffNames(Collection<UUID> staffIds) {
		return store.staffNames(staffIds);
	}

	/** Grants the DRIVER role; repeating it changes nothing. The driver module calls it on approval. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void grantDriverRole(UUID userId) {
		store.grantDriverRole(userId, clock.instant());
	}

	public record Contact(String firstName, String lastName, String phoneMasked) {
	}

}
