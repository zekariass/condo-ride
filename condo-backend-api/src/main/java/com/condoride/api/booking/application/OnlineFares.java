package com.condoride.api.booking.application;

import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.RefundReason;
import com.condoride.api.payment.application.PaymentReceiver.ReceivedPayment;
import com.condoride.api.platform.money.Money;

/**
 * The books of what passengers pay online (payments document §6.1, §6.9). Condo Ride holds it until the ride ends; then
 * {@link RideSettlement} gives it to the driver. Settlement implements it, without booking depending on that module.
 * Called inside the transaction of the change that it belongs to.
 */
public interface OnlineFares {

	/** The provider has confirmed it, so it is held for the booking, whatever became of that. */
	void received(UUID bookingId, ReceivedPayment payment);

	/** A part of what is held for the booking, or all of it, is owed to the passenger instead. */
	void giveBack(UUID bookingId, UUID paymentId, Money amount, RefundReason reason);

}
