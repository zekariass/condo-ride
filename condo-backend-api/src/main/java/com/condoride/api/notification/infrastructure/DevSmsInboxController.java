package com.condoride.api.notification.infrastructure;

import java.util.List;

import com.condoride.api.platform.security.DevOnlyEndpoint;
import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /dev/v1/sms-inbox?phone=+2519…}: local development and tests only, never part of the API contract.
 * Same condition as {@link DevSmsInbox}; as a {@link DevOnlyEndpoint} it is public exactly when it exists.
 */
@Hidden
@RestController
@ConditionalOnProperty(name = DevSmsInbox.PROVIDER_PROPERTY, havingValue = DevSmsInbox.PROVIDER)
class DevSmsInboxController implements DevOnlyEndpoint {

	static final String PATH = "/dev/v1/sms-inbox";

	private final DevSmsInbox inbox;

	DevSmsInboxController(DevSmsInbox inbox) {
		this.inbox = inbox;
	}

	@Override
	public List<String> publicGetPaths() {
		return List.of(PATH);
	}

	@GetMapping(PATH)
	List<DevSmsInbox.Message> inbox(@RequestParam String phone) {
		return inbox.forPhone(phone);
	}

}
