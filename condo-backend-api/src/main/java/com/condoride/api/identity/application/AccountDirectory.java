package com.condoride.api.identity.application;

import java.time.Clock;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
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
