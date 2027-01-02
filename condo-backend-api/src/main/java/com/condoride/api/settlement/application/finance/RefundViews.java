package com.condoride.api.settlement.application.finance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.admin.application.ApprovalViews.StaffReference;
import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.payment.application.PaymentCodes.RefundReason;
import com.condoride.api.platform.money.Money;
import com.condoride.api.settlement.application.finance.FinanceCommands.TransferMethod;
import io.swagger.v3.oas.annotations.media.Schema;

/** Money that goes back to passengers, as finance staff see it (API specification §2.9.8). */
public final class RefundViews {

	private RefundViews() {
	}

	public enum RefundFilter {

		/** Also those that wait for an approval. */
		TO_SEND, SENT

	}

	@Schema(name = "RefundState")
	public enum RefundState {

		TO_SEND, WAITS_FOR_APPROVAL, SENT

	}

	/**
	 * @param owedSince when it became clear that the money goes back
	 * @param needsApproval more than one person may record alone
	 * @param approvalId of the open request
	 */
	@Schema(name = "AdminRefund")
	public record AdminRefund(UUID id, RefundState state, RefundPassenger passenger, Money amount, RefundReason reason,
			Instant owedSince, RefundBooking booking, RefundPayment payment, boolean needsApproval,
			@Schema(types = { "string", "null" }) UUID approvalId, @Schema(nullable = true) SentRefund sent) {
	}

	/** @param name empty for an account that was deleted after the money was sent */
	@Schema(name = "RefundPassenger")
	public record RefundPassenger(UUID id, String name, String phoneMasked) {
	}

	@Schema(name = "RefundBooking")
	public record RefundBooking(UUID id, String code, String routeCode, Instant pickupAt) {
	}

	/**
	 * What was paid, to find the payment at the provider.
	 *
	 * @param reference ours, which the provider shows too
	 */
	@Schema(name = "RefundPayment")
	public record RefundPayment(Money amount, Instant at, Provider provider, String reference,
			@Schema(types = { "string", "null" }) String providerReference) {
	}

	/** @param sentOn the day of the transfer; {@code recordedAt}: when somebody wrote it down */
	@Schema(name = "SentRefund")
	public record SentRefund(TransferMethod method, String reference, LocalDate sentOn, StaffReference recordedBy,
			Instant recordedAt) {

		/** Leaves out the reference. */
		@Override
		public String toString() {
			return "SentRefund[method=" + method + "]";
		}

	}

	/**
	 * @param waitingSince of the one that waits longest
	 * @param approvalAbove a larger refund needs a second person
	 */
	@Schema(name = "RefundSummary")
	public record RefundSummary(int toSend, Money amountToSend,
			@Schema(types = { "string", "null" }) Instant waitingSince, int sentThisMonth, Money amountSentThisMonth,
			Money approvalAbove) {
	}

	@Schema(name = "RefundContact")
	public record RefundContact(String phone) {

		/** Leaves out the phone number. */
		@Override
		public String toString() {
			return "RefundContact[]";
		}

	}

}
