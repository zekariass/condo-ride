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
 * Local development only: one account per role next to the bootstrap admin, because PLATFORM_ADMIN does not include
 * other roles (W-18) and pricing needs two people. Like the admin, each account enrols MFA at its first sign-in.
 */
@Component
@Profile("local")
class LocalStaffSeed implements ApplicationRunner {

	static final List<Account> ACCOUNTS = List.of(
			new Account("officer@condoride.local", "condo-ride-local-officer", "Local Verification Officer",
					StaffRole.VERIFICATION_OFFICER),
			new Account("finance@condoride.local", "condo-ride-local-finance", "Local Finance Officer",
					StaffRole.FINANCE_OFFICER),
			new Account("approver@condoride.local", "condo-ride-local-approver", "Local Finance Approver",
					StaffRole.FINANCE_APPROVER));

	private static final Logger log = LoggerFactory.getLogger(LocalStaffSeed.class);

	private final StaffBootstrap bootstrap;

	private final StaffAccounts accounts;

	private final StaffUserStore staff;

	private final TransactionTemplate tx;

	LocalStaffSeed(StaffBootstrap bootstrap, StaffAccounts accounts, StaffUserStore staff, TransactionTemplate tx) {
		this.bootstrap = bootstrap;
		this.accounts = accounts;
		this.staff = staff;
		this.tx = tx;
	}

	@Override
	public void run(ApplicationArguments args) {
		// The admin is only created while there are no staff users, so it must come first; running it twice is harmless.
		bootstrap.run(args);
		ACCOUNTS.forEach(this::create);
	}

	private void create(Account account) {
		if (staff.findByEmail(account.email()).isPresent()) {
			return;
		}
		String hash = accounts.hashPassword(account.password());
		tx.executeWithoutResult(status -> {
			staff.lockForBootstrap();
			if (staff.findByEmail(account.email()).isEmpty()) {
				accounts.createInTransaction(Ids.newId(), account.email(), account.fullName(), hash,
						List.of(StaffRoleAssignment.global(account.role())), null);
				log.info("Created the local staff account for {}", account.role());
			}
		});
	}

	record Account(String email, String password, String fullName, StaffRole role) {
	}

}
