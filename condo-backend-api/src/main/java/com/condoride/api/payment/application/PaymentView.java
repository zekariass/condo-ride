package com.condoride.api.payment.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.Method;
import com.condoride.api.payment.application.PaymentCodes.Purpose;
import com.condoride.api.payment.application.PaymentCodes.Status;
import com.condoride.api.platform.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;

/** What the payer sees. @param checkoutUrl of the provider's page, only while it can be paid */
@Schema(name = "OnlinePayment")
public record PaymentView(UUID id, Purpose purpose, Method method, Money amount, Status status,
		@Schema(types = { "string", "null" }) String checkoutUrl, Instant createdAt, Instant expiresAt) {
}
