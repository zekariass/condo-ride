package com.condoride.api.ledger.application;

/** Chart of accounts (payments document §7). The platform's accounts are created by a migration, the others when used. */
public enum LedgerAccount {

	BANK("1010", Type.ASSET, Owner.PLATFORM),
	CLEARING_CHAPA("1110", Type.ASSET, Owner.PLATFORM),
	CLEARING_ARIFPAY("1120", Type.ASSET, Owner.PLATFORM),
	/** Commission a driver owes for cash rides. */
	DRIVER_COMMISSION_RECEIVABLE("1310", Type.ASSET, Owner.DRIVER),
	DRIVER_ADJUSTMENTS_RECEIVABLE("1320", Type.ASSET, Owner.DRIVER),
	BOOKING_FUNDS_HELD("2110", Type.LIABILITY, Owner.PLATFORM),
	PASSENGER_DEPOSITED_BALANCE("2210", Type.LIABILITY, Owner.PASSENGER),
	PASSENGER_PROMOTIONAL_BALANCE("2220", Type.LIABILITY, Owner.PASSENGER),
	DRIVER_EARNINGS_PAYABLE("2310", Type.LIABILITY, Owner.DRIVER),
	DRIVER_PREPAID_BALANCE("2320", Type.LIABILITY, Owner.DRIVER),
	REFUNDS_PAYABLE("2410", Type.LIABILITY, Owner.PLATFORM),
	PAYOUTS_IN_TRANSIT("2420", Type.LIABILITY, Owner.PLATFORM),
	UNIDENTIFIED_RECEIPTS("2430", Type.LIABILITY, Owner.PLATFORM),
	VAT_PAYABLE("2510", Type.LIABILITY, Owner.PLATFORM),
	WITHHOLDING_TAX_PAYABLE("2520", Type.LIABILITY, Owner.PLATFORM),
	COMMISSION_REVENUE("4110", Type.REVENUE, Owner.PLATFORM),
	PLATFORM_FEE_REVENUE("4120", Type.REVENUE, Owner.PLATFORM),
	GATEWAY_FEE_EXPENSE("5110", Type.EXPENSE, Owner.PLATFORM),
	DRIVER_INCENTIVE_EXPENSE("5210", Type.EXPENSE, Owner.PLATFORM),
	PASSENGER_PROMOTION_EXPENSE("5220", Type.EXPENSE, Owner.PLATFORM),
	BAD_DEBT_EXPENSE("5310", Type.EXPENSE, Owner.PLATFORM),
	GOODWILL_EXPENSE("5320", Type.EXPENSE, Owner.PLATFORM);

	public enum Type {

		ASSET, LIABILITY, REVENUE, EXPENSE

	}

	public enum Owner {

		PLATFORM, PASSENGER, DRIVER

	}

	private final String code;

	private final Type type;

	private final Owner owner;

	LedgerAccount(String code, Type type, Owner owner) {
		this.code = code;
		this.type = type;
		this.owner = owner;
	}

	public String code() {
		return code;
	}

	public Type type() {
		return type;
	}

	public Owner owner() {
		return owner;
	}

	/** The side on which the balance grows. */
	public Direction normalBalance() {
		return type == Type.ASSET || type == Type.EXPENSE ? Direction.DEBIT : Direction.CREDIT;
	}

	/** Nobody's own account goes below zero. */
	public boolean mayBeNegative() {
		return owner == Owner.PLATFORM;
	}

	public static LedgerAccount ofCode(String code) {
		for (LedgerAccount account : values()) {
			if (account.code.equals(code)) {
				return account;
			}
		}
		throw new IllegalArgumentException("unknown account " + code);
	}

}
