package com.condoride.api.notification.infrastructure;

import java.time.Clock;
import java.util.List;

import com.condoride.api.notification.application.PushSender;
import com.condoride.api.notification.application.Recipients;
import com.condoride.api.platform.security.DevOnlyEndpoint;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/** Exactly one push provider, and the inbox that shows pushes to anybody only under local or test. */
class PushProviderConditionTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withBean(Clock.class, Clock::systemUTC)
		.withBean(Recipients.class, () -> Mockito.mock(Recipients.class))
		.withBean(RestClient.Builder.class, RestClient::builder)
		.withBean(ExpoPushProperties.class,
				() -> new ExpoPushProperties(java.net.URI.create("http://127.0.0.1:1"), "", java.time.Duration.ofSeconds(1),
						java.time.Duration.ofSeconds(1)))
		.withUserConfiguration(DevPushInbox.class, DevPushInboxController.class, UnavailablePushSender.class,
				ExpoPushSender.class);

	@Test
	void nothingIsSentUnlessConfigured() {
		runner.run(context -> assertThat(context).doesNotHaveBean(DevOnlyEndpoint.class)
			.getBean(PushSender.class)
			.isInstanceOf(UnavailablePushSender.class));
		runner.withPropertyValues("condoride.push.provider=expo")
			.run(context -> assertThat(context).doesNotHaveBean(DevOnlyEndpoint.class)
				.getBean(PushSender.class)
				.isInstanceOf(ExpoPushSender.class));
	}

	@Test
	void theInboxNeedsADevelopmentProfile() {
		ApplicationContextRunner inbox = runner.withPropertyValues("condoride.push.provider=dev-inbox");
		inbox.withInitializer(context -> context.getEnvironment().setActiveProfiles("test"))
			.run(context -> assertThat(context.getBean(DevOnlyEndpoint.class).publicGetPaths())
				.isEqualTo(List.of("/dev/v1/push-inbox")));
		for (String[] profiles : new String[][] { {}, { "prod" }, { "staging" } }) {
			inbox.withInitializer(context -> context.getEnvironment().setActiveProfiles(profiles))
				.run(context -> assertThat(context).hasFailed()
					.getFailure()
					.rootCause()
					.hasMessageContaining("only under the local or test profile"));
		}
	}

}
