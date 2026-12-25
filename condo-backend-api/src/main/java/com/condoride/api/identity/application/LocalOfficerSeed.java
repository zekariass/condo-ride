package com.condoride.api.identity.application;

import java.util.List;

import com.condoride.api.identity.infrastructure.StaffUserStore;
import com.condoride.api.platform.id.Ids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Local development only: a VERIFICATION_OFFICER next to the bootstrap admin, because PLATFORM_ADMIN does not include
 * other roles (W-18). Like the admin, the account enrols MFA at its first sign-in.
 */
@Component
@Profile("local")
class LocalOfficerSeed implements ApplicationRunner {

	static final String EMAIL = "officer@condoride.local";

	static final String PASSWORD = "condo-ride-local-officer";

	private static final Logger log = LoggerFactory.getLogger(LocalOfficerSeed.class);

	private final StaffBootstrap bootstrap;

	private final StaffAccounts accounts;

	private final StaffUserStore staff;

	private final TransactionTemplate tx;

	LocalOfficerSeed(StaffBootstrap bootstrap, StaffAccounts accounts, StaffUserStore staff, TransactionTemplate tx) {
		this.bootstrap = bootstrap;
		this.accounts = accounts;
		this.staff = staff;
		this.tx = tx;
	}

	@Override
	public void run(ApplicationArguments args) {
		// The admin is only created while there are no staff users, so it must come first; running it twice is harmless.
		bootstrap.run(args);
		if (staff.findByEmail(EMAIL).isPresent()) {
			return;
		}
		String hash = accounts.hashPassword(PASSWORD);
		tx.executeWithoutResult(status -> {
			staff.lockForBootstrap();
			if (staff.findByEmail(EMAIL).isEmpty()) {
				accounts.createInTransaction(Ids.newId(), EMAIL, "Local Verification Officer", hash,
						List.of(StaffRoleAssignment.global(StaffRole.VERIFICATION_OFFICER)), null);
				log.info("Created the local verification officer");
			}
		});
	}

}
