package com.condoride.api.payment.application;

import java.util.List;

import org.springframework.stereotype.Component;

import com.condoride.api.admin.application.FeatureFlags;

/** Whether the platform takes online payments now: switched on, and with a provider that can collect. */
@Component
public class OnlinePayment {

	static final String FLAG = "digital_payments";

	private final FeatureFlags flags;

	private final boolean hasProvider;

	OnlinePayment(FeatureFlags flags, List<PaymentProvider> providers, PaymentsProperties properties) {
		this.flags = flags;
		this.hasProvider = providers.stream().anyMatch(provider -> provider.code() == properties.provider());
	}

	/** Payments that have started are finished, whatever this says. */
	public boolean on() {
		return hasProvider && flags.isEnabled(FLAG);
	}

}
