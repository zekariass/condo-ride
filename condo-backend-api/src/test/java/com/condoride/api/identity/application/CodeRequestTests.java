package com.condoride.api.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import com.condoride.api.IntegrationTest;
import com.condoride.api.TestNumbers;
import com.condoride.api.admin.application.AppConfigProperties;
import com.condoride.api.identity.application.PhoneSignIn.CodeSent;
import com.condoride.api.identity.application.PhoneSignIn.Verification;
import com.condoride.api.identity.infrastructure.ClosureStore;
import com.condoride.api.identity.infrastructure.ConsentStore;
import com.condoride.api.identity.infrastructure.DeviceStore;
import com.condoride.api.identity.infrastructure.OtpChallengeStore;
import com.condoride.api.identity.infrastructure.RefreshTokenStore;
import com.condoride.api.identity.infrastructure.UserStore;
import com.condoride.api.notification.application.SmsSender;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.jooq.identity.Tables.OTP_CHALLENGES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Requesting a code when the SMS cannot be sent (API specification §2.1): the code the user already has must keep
 * working. Uses a {@link PhoneSignIn} wired to an SMS sender that can be made to fail, around the dev inbox.
 */
@IntegrationTest
class CodeRequestTests {

	@Autowired
	IdentityProperties properties;

	@Autowired
	OtpChallengeStore challenges;

	@Autowired
	UserStore users;

	@Autowired
	ClosureStore closures;

	@Autowired
	RefreshTokenStore refreshTokens;

	@Autowired
	DeviceStore devices;

	@Autowired
	ConsentStore consents;

	@Autowired
	SmsSender inbox;

	@Autowired
	RateLimiter rateLimiter;

	@Autowired
	RateLimitKeys keys;

	@Autowired
	AppConfigProperties appConfig;

	@Autowired
	AccessTokens accessTokens;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	Clock clock;

	@Autowired
	DSLContext db;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	MockMvc mvc;

	private final AtomicBoolean smsDown = new AtomicBoolean();

	private PhoneSignIn signIn;

	@BeforeEach
	void wire() {
		SmsSender flaky = new SmsSender() {
			@Override
			public void sendOtp(String phone, String code, Duration validFor, String language) {
				if (smsDown.get()) {
					throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
				}
				inbox.sendOtp(phone, code, validFor, language);
			}

			@Override
			public String sendText(String phone, String text) {
				throw new UnsupportedOperationException();
			}
		};
		signIn = new PhoneSignIn(properties, challenges, users, closures, refreshTokens, devices, consents, flaky,
				rateLimiter, keys, appConfig, accessTokens, tx, clock, new Tally(new SimpleMeterRegistry()));
	}

	@Test
	void aCodeThatCannotBeSentLeavesTheOpenCodeWorking() throws Exception {
		String national = "9" + TestNumbers.next();
		String device = "test-" + UUID.randomUUID();
		CodeSent first = signIn.requestCode("0" + national, device, "am", "127.0.0.1");
		String firstCode = codeSentTo("+251" + national);
		redis.delete(redis.keys("rl:otp:resend:*"));

		smsDown.set(true);
		assertThatThrownBy(() -> signIn.requestCode("0" + national, device, "am", "127.0.0.1"))
			.isInstanceOfSatisfying(ApiException.class,
					ex -> assertThat(ex.code()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
		assertThat(openChallenges("+251" + national)).containsExactly(first.challengeId());

		// Nothing was sent, so there is no resend cooldown: once SMS works again the next code replaces the first.
		smsDown.set(false);
		CodeSent second = signIn.requestCode("0" + national, device, "am", "127.0.0.1");
		assertThat(openChallenges("+251" + national)).containsExactly(second.challengeId());
		assertThatThrownBy(() -> signIn.verify(verification(first.challengeId(), firstCode, device), "127.0.0.1"))
			.isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.code()).isEqualTo(ErrorCode.OTP_EXPIRED));
		assertThat(signIn.verify(verification(second.challengeId(), codeSentTo("+251" + national), device), "127.0.0.1")
			.newUser()).isTrue();
	}

	private List<UUID> openChallenges(String phoneE164) {
		return db.select(OTP_CHALLENGES.ID)
			.from(OTP_CHALLENGES)
			.where(OTP_CHALLENGES.PHONE_E164.eq(phoneE164).and(OTP_CHALLENGES.CONSUMED_AT.isNull()))
			.fetch(OTP_CHALLENGES.ID);
	}

	private Verification verification(UUID challengeId, String code, String device) {
		return new Verification(challengeId, code, device, "IOS", "0.1.0", "am", appConfig.termsVersion(),
				appConfig.privacyVersion());
	}

	private String codeSentTo(String phoneE164) throws Exception {
		String body = mvc.perform(get("/dev/v1/sms-inbox").param("phone", phoneE164))
			.andReturn()
			.getResponse()
			.getContentAsString();
		return JsonPath.<List<String>>read(body, "$[*].code").getFirst();
	}

}
