package com.condoride.api.reward.application;

import java.util.EnumSet;
import java.util.Set;

/** Codes of the {@code reward} schema that are part of the API. */
public final class RewardTypes {

	private RewardTypes() {
	}

	public enum Audience {

		DRIVERS, PASSENGERS;

		public Set<ProgrammeKind> kinds() {
			return this == DRIVERS ? EnumSet.of(ProgrammeKind.CASH_REWARD, ProgrammeKind.COMMISSION_FREE_JOURNEY)
					: EnumSet.of(ProgrammeKind.CASHBACK, ProgrammeKind.REFERRAL);
		}

	}

	/** For drivers there are exactly the first two (product requirements §18). */
	public enum ProgrammeKind {

		CASH_REWARD, COMMISSION_FREE_JOURNEY, CASHBACK, REFERRAL;

		public Audience audience() {
			return this == CASH_REWARD || this == COMMISSION_FREE_JOURNEY ? Audience.DRIVERS : Audience.PASSENGERS;
		}

	}

	public enum ProgrammeStatus {

		DRAFT, ACTIVE, PAUSED, ENDED

	}

	/** What is counted for a driver. */
	public enum Metric {

		COMPLETED_RIDES, OCCUPIED_SEATS, ON_TIME_RIDES

	}

	/** In which time; WHOLE: from the start of the programme to its end. */
	public enum Period {

		WEEKLY, MONTHLY, WHOLE

	}

	public enum AwardStatus {

		/** Money, on the driver's earnings balance. */
		PAID,
		/** There are free journeys left. */
		ACTIVE, USED, EXPIRED, TAKEN_BACK

	}

	public enum CreditStatus {

		ACTIVE, USED, EXPIRED, TAKEN_BACK

	}

	public enum CreditSource {

		CASHBACK, INVITED_SOMEBODY, WAS_INVITED

	}

}
