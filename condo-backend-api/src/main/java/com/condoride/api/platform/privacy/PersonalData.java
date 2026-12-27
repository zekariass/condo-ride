package com.condoride.api.platform.privacy;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.platform.money.Money;

/**
 * What a module knows about a person (technical design §20.3). Every module with such data implements it; the identity
 * module asks all of them when somebody wants a copy of their data or their account deleted, without knowing them.
 * <p>
 * A new table with something about a person belongs into {@link #copyTo} and, unless the law wants it kept, into
 * {@link #erase}.
 */
public interface PersonalData {

	/** What has to be finished before the account can be closed. */
	default Set<OpenBusiness> openBusiness(UUID userId) {
		return Set.of();
	}

	/** What the person loses with the account, although nothing is open. */
	default Money lostWithAccount(UUID userId) {
		return Money.etb(0);
	}

	/**
	 * The account was closed a moment ago and can still come back: stop what goes on by itself, delete nothing. In the
	 * transaction of the closing.
	 */
	default void closing(UUID userId, Instant now) {
	}

	/**
	 * Deletes what says something about the person, for good. Records that others or the law need stay, with the id of
	 * the account only. In one transaction with all other modules; it can be asked for again after a failure.
	 */
	default void erase(UUID userId, Instant now) {
	}

	/** Never anything that would tell the person about somebody else who did not mean them to know. */
	void copyTo(UUID userId, DataCopy copy);

}
