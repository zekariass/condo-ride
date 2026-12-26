package com.condoride.api.passenger.application;

import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.passenger.infrastructure.TrustedContactStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The people a user chose to be told when they call for help (product requirements §20). Riders and drivers have them
 * alike. Adding the first one is the consent to it, which the app asks for in so many words; removing the last one
 * withdraws it.
 */
@Service
public class TrustedContacts {

	/** Enough to reach somebody, and few enough that everybody on it is meant. */
	public static final int MAX = 3;

	/** Of the text the app shows before the first contact is added. Raise it when that text changes. */
	static final String CONSENT_VERSION = "2026-12";

	private final TrustedContactStore contacts;

	private final AccountDirectory accounts;

	private final Clock clock;

	TrustedContacts(TrustedContactStore contacts, AccountDirectory accounts, Clock clock) {
		this.contacts = contacts;
		this.accounts = accounts;
		this.clock = clock;
	}

	/** In the order they were added. */
	public List<TrustedContact> of(UUID userId) {
		return contacts.list(userId);
	}

	/** Adding a number again only changes the name. */
	@Transactional
	public TrustedContact add(UUID userId, String name, String typedPhone) {
		String phone = accounts.mobileNumber(typedPhone)
			.orElseThrow(() -> FieldErrors.of("phone", "must be an Ethiopian mobile number"));
		if (phone.equals(accounts.reachable(Set.of(userId)).get(userId).phoneE164())) {
			throw FieldErrors.of("phone", "must not be your own number");
		}
		contacts.lockUser(userId);
		List<TrustedContact> existing = contacts.list(userId);
		TrustedContact contact = existing.stream()
			.filter(other -> other.phone().equals(phone))
			.findFirst()
			.map(other -> new TrustedContact(other.id(), name.strip(), phone))
			.orElseGet(() -> new TrustedContact(Ids.newId(), name.strip(), phone));
		if (existing.size() >= MAX && existing.stream().noneMatch(other -> other.id().equals(contact.id()))) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.trustedContact.tooMany", MAX);
		}
		contacts.save(userId, contact, clock.instant());
		accounts.trustedContactSharing(userId, CONSENT_VERSION);
		return contact;
	}

	/** Also when it is gone already. */
	@Transactional
	public void remove(UUID userId, UUID id) {
		contacts.lockUser(userId);
		contacts.delete(userId, id);
		if (contacts.list(userId).isEmpty()) {
			accounts.withdrawTrustedContactSharing(userId);
		}
	}

}
