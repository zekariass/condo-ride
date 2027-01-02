package com.condoride.api.payment.api;

import java.util.UUID;

import com.condoride.api.payment.application.PaymentView;
import com.condoride.api.payment.application.Payments;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** My online payments (API specification §3.9a). They are started where the money is for. */
@Tag(name = "Payments")
@RestController
class PaymentController {

	private final Payments payments;

	PaymentController(Payments payments) {
		this.payments = payments;
	}

	@Operation(operationId = "getMyPayment", summary = "What became of an online payment; ask every 3 seconds while it is PENDING")
	@GetMapping("/v1/payments/{id}")
	PaymentView get(@PathVariable UUID id) {
		return payments.get(id, CurrentUser.id());
	}

}
