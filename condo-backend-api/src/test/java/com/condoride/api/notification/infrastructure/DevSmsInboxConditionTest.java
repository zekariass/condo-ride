package com.condoride.api.notification.infrastructure;

import java.time.Clock;

import com.condoride.api.platform.security.DevOnlyEndpoint;
import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.support.StaticMessageSource;

import static org.assertj.core.api.Assertions.assertThat;

/** The dev SMS inbox exposes every sign-in code: it exists only when asked for, and only under local or test. */
class DevSmsInboxConditionTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withBean(Clock.class, Clock::systemUTC)
		.withBean(SmsTexts.class, () -> new SmsTexts(new StaticMessageSource()))
		.withUserConfiguration(DevSmsInbox.class, DevSmsInboxController.class);

	@Test
	void absentUnlessConfigured() {
		runner.run(context -> assertThat(context).hasNotFailed()
			.doesNotHaveBean(DevSmsInbox.class)
			.doesNotHaveBean(DevOnlyEndpoint.class));
		runner.withPropertyValues("condoride.sms.provider=none")
			.run(context -> assertThat(context).doesNotHaveBean(DevOnlyEndpoint.class));
	}

	@Test
	void theInboxAndItsPublicEndpointComeTogetherInAnyCase() {
		for (String profile : new String[] { "local", "test" }) {
			runner.withPropertyValues("condoride.sms.provider=DEV-INBOX")
				.withInitializer(context -> context.getEnvironment().setActiveProfiles(profile))
				.run(context -> assertThat(context).hasSingleBean(DevSmsInbox.class)
					.hasSingleBean(DevSmsInboxController.class)
					.getBean(DevOnlyEndpoint.class)
					.extracting(DevOnlyEndpoint::publicGetPaths)
					.asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
					.containsExactly("/dev/v1/sms-inbox"));
		}
	}

	@Test
	void anyOtherProfileRefusesToStart() {
		for (String[] profiles : new String[][] { {}, { "prod" }, { "staging" }, { "production" }, { "Local" } }) {
			runner.withPropertyValues("condoride.sms.provider=dev-inbox")
				.withInitializer(context -> context.getEnvironment().setActiveProfiles(profiles))
				.run(context -> assertThat(context).hasFailed()
					.getFailure()
					.rootCause()
					.hasMessageContaining("only under the local or test profile"));
		}
	}

}
