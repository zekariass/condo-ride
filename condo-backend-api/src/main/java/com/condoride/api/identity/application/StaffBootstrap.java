package com.condoride.api.identity.application;

import java.util.List;
import java.util.UUID;

import com.condoride.api.identity.infrastructure.StaffUserStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.logging.Redact;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates the first {@code PLATFORM_ADMIN} (global) at startup when {@code condoride.staff.bootstrap.email} is set
 * and there are no staff users yet. The {@code local} profile uses this to seed {@code admin@condoride.local}; in
 * staging and production the values come from {@code CONDO_BOOTSTRAP_ADMIN_*}, and the local development password
 * is refused there. The account enrols MFA at its first sign-in.
 */
@Component
class StaffBootstrap implements ApplicationRunner {

	/** The documented password of the local seed account (application-local.yaml). */
	static final String LOCAL_DEV_PASSWORD = "condo-ride-local-admin";

	private static final Logger log = LoggerFactory.getLogger(StaffBootstrap.class);

	private final StaffProperties properties;

	private final StaffAccounts accounts;

	private final StaffUserStore staff;

	private final TransactionTemplate tx;

	private final Environment environment;

	StaffBootstrap(StaffProperties properties, StaffAccounts accounts, StaffUserStore staff, TransactionTemplate tx,
			Environment environment) {
		this.properties = properties;
		this.accounts = accounts;
		this.staff = staff;
		this.tx = tx;
		this.environment = environment;
	}

	@Override
	public void run(ApplicationArguments args) {
		StaffProperties.Bootstrap bootstrap = properties.bootstrap();
		if (!bootstrap.configured()) {
			return;
		}
		if (environment.acceptsProfiles(Profiles.of("prod", "staging"))
				&& LOCAL_DEV_PASSWORD.equals(bootstrap.password())) {
			throw new IllegalStateException("the local development admin password is not allowed in staging or production");
		}
		if (bootstrap.fullName() == null || bootstrap.fullName().isBlank()) {
			throw new IllegalStateException("condoride.staff.bootstrap.full-name is required with the bootstrap email");
		}
		String hash = accounts.hashPassword(bootstrap.password());
		UUID id = Ids.newId();
		Boolean created = tx.execute(status -> {
			staff.lockForBootstrap();
			if (staff.any()) {
				return false;
			}
			accounts.createInTransaction(id, bootstrap.email(), bootstrap.fullName(), hash,
					List.of(StaffRoleAssignment.global(StaffRole.PLATFORM_ADMIN)), null);
			return true;
		});
		if (Boolean.TRUE.equals(created)) {
			log.info("Created the first platform admin {} ({})", id, Redact.email(bootstrap.email()));
		}
	}

}
