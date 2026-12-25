package com.condoride.api.identity.application;

import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.identity.infrastructure.StaffUserStore;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** The local staff accounts: one role each, created once, never outside the local profile. */
@IntegrationTest
class LocalStaffSeedTests {

	@Autowired
	ApplicationContext context;

	@Autowired
	StaffBootstrap bootstrap;

	@Autowired
	StaffAccounts accounts;

	@Autowired
	StaffUserStore staff;

	@Autowired
	StaffAccess access;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	DSLContext db;

	@Test
	void isNotABeanOutsideTheLocalProfile() {
		assertThat(context.getBeanNamesForType(LocalStaffSeed.class)).isEmpty();
	}

	@Test
	@Transactional
	void createsOneAccountPerRoleOnce() {
		LocalStaffSeed seed = new LocalStaffSeed(bootstrap, accounts, staff, tx);
		seed.run(null);
		seed.run(null);
		LocalStaffSeed.ACCOUNTS.forEach(account -> {
			List<UUID> ids = db.fetch("SELECT id FROM identity.staff_users WHERE email = ?::citext", account.email())
				.getValues(0, UUID.class);
			assertThat(ids).hasSize(1);
			assertThat(access.roles(ids.getFirst())).containsExactly(StaffRoleAssignment.global(account.role()));
		});
	}

}
