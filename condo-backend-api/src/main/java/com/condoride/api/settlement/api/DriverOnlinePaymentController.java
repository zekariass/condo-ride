package com.condoride.api.settlement.api;

import java.util.Set;
import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.Method;
import com.condoride.api.payment.application.PaymentView;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.settlement.application.OnlinePayments;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A driver pays Condo Ride online (API specification §3.9a). */
@Tag(name = "Driver wallet")
@RestController
@RequestMapping("/v1/driver")
@PreAuthorize("hasRole('DRIVER')")
class DriverOnlinePaymentController {

	private final OnlinePayments payments;

	DriverOnlinePaymentController(OnlinePayments payments) {
		this.payments = payments;
	}

	@Operation(operationId = "startDeposit", summary = "Starts a deposit to the prepaid balance; open checkoutUrl to pay")
	@PostMapping("/deposits")
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	PaymentView deposit(@Valid @RequestBody DepositRequest request) {
		return payments.deposit(CurrentUser.id(), request.amountMinor(), request.method());
	}

	@Operation(operationId = "startSettlement", summary = "Starts a payment of the commission owed; open checkoutUrl to pay")
	@PostMapping("/settlements")
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	PaymentView settle(@Valid @RequestBody PayCommissionRequest request) {
		return payments.settle(CurrentUser.id(), request.liabilityIds(), request.method());
	}

	@Schema(name = "DepositRequest")
	record DepositRequest(@Min(1) long amountMinor, @NotNull Method method) {
	}

	/** @param liabilityIds to pay only these, whole; left out: everything that is owed */
	@Schema(name = "PayCommissionRequest")
	record PayCommissionRequest(@NotNull Method method,
			@Schema(types = { "array", "null" }) @Size(max = 200) Set<@NotNull UUID> liabilityIds) {
	}

}
