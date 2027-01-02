package com.condoride.api.payment.api;

import java.io.IOException;

import com.condoride.api.payment.application.PaymentWebhooks;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** For payment providers (API specification §2.8). Open to everybody, so it believes nothing ({@link PaymentWebhooks}). */
@Hidden
@RestController
class PaymentWebhookController {

	private static final int LARGEST = 64 * 1024;

	private final PaymentWebhooks webhooks;

	PaymentWebhookController(PaymentWebhooks webhooks) {
		this.webhooks = webhooks;
	}

	/** The body is read as it came: the signature is about its bytes. */
	@PostMapping("/webhooks/{provider}")
	void receive(@PathVariable String provider, HttpServletRequest request) throws IOException {
		byte[] body = request.getInputStream().readNBytes(LARGEST + 1);
		if (body.length > LARGEST) {
			throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE);
		}
		webhooks.receive(provider, request.getRemoteAddr(), request::getHeader, body);
	}

}
