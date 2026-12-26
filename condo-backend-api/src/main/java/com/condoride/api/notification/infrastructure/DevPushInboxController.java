package com.condoride.api.notification.infrastructure;

import java.util.List;

import com.condoride.api.platform.security.DevOnlyEndpoint;
import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /dev/v1/push-inbox?phone=+2519…}: local development and tests only, like {@link DevSmsInboxController}. */
@Hidden
@RestController
@ConditionalOnProperty(name = DevPushInbox.PROVIDER_PROPERTY, havingValue = DevPushInbox.PROVIDER)
class DevPushInboxController implements DevOnlyEndpoint {

	static final String PATH = "/dev/v1/push-inbox";

	private final DevPushInbox inbox;

	DevPushInboxController(DevPushInbox inbox) {
		this.inbox = inbox;
	}

	@Override
	public List<String> publicGetPaths() {
		return List.of(PATH);
	}

	@GetMapping(PATH)
	List<DevPushInbox.Message> inbox(@RequestParam String phone) {
		return inbox.forPhone(phone);
	}

}
