package com.condoride.api.identity.api;

import java.time.LocalDate;

import com.condoride.api.admin.application.AppConfigProperties;
import com.condoride.api.identity.api.MeResponse.NewPolicyView;
import com.condoride.api.identity.application.Profiles.NewPolicy;
import com.condoride.api.identity.application.Profiles.PolicyDocument;
import org.junit.jupiter.api.Test;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** What the app is told about a new version comes from {@code condoride.app.terms-change} and {@code privacy-change}. */
class NewPolicyTests {

	private final ApplicationContextRunner context = new ApplicationContextRunner().withUserConfiguration(Config.class)
		.withPropertyValues("condoride.app.min-supported-version=0.1.0", "condoride.app.latest-version=0.1.0",
				"condoride.app.website-url=https://example.org", "condoride.app.terms-version=2",
				"condoride.app.privacy-version=1", "condoride.app.emergency-numbers[0].key=police",
				"condoride.app.emergency-numbers[0].number=991");

	@Test
	void saysFromWhenAndWhatChanges() {
		context
			.withPropertyValues("condoride.app.terms-change.from=2027-03-01", "condoride.app.terms-change.en=Cancel later.",
					"condoride.app.terms-change.am=ዘግይተው ይሰርዙ።")
			.run(started -> {
				AppConfigProperties config = started.getBean(AppConfigProperties.class);
				assertThat(NewPolicyView.of(new NewPolicy(PolicyDocument.TERMS, config.termsVersion(), config.termsChange())))
					.isEqualTo(new NewPolicyView(PolicyDocument.TERMS, "2", LocalDate.of(2027, 3, 1), "Cancel later.",
							"ዘግይተው ይሰርዙ።"));
				assertThat(config.privacyChange()).isNull();
			});
	}

	@Test
	void isStillToldWhenNothingWasWrittenAboutTheVersion() {
		assertThat(NewPolicyView.of(new NewPolicy(PolicyDocument.PRIVACY, "3", null)))
			.isEqualTo(new NewPolicyView(PolicyDocument.PRIVACY, "3", null, null, null));
	}

	@Test
	void aChangeNeedsItsDateAndBothLanguages() {
		context.withPropertyValues("condoride.app.terms-change.en=Only English.")
			.run(started -> assertThat(started).hasFailed());
	}

	@EnableConfigurationProperties(AppConfigProperties.class)
	static class Config {

	}

}
