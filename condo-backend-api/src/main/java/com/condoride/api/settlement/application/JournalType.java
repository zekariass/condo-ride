package com.condoride.api.settlement.application;

/** {@code ledger_journals.journal_type} of what this module posts (payments document §6). */
enum JournalType {

	/** J1 */
	FARE_RECEIVED,
	/** J2 */
	ONLINE_FARES,
	/** §6.9 */
	FARE_GIVEN_BACK,
	/** §6.9, when somebody has sent the money */
	REFUND_SENT,
	/** J4 */
	CASH_COMMISSION,
	/** J5 */
	PREPAID_DEPOSIT,
	/** J6 */
	PREPAID_APPLIED,
	/** J3 */
	PROCEEDS_APPLIED,
	/** J3, when the driver asks for it */
	EARNINGS_APPLIED,
	/** J7 */
	DIRECT_SETTLEMENT,
	/** §6.5a */
	MANUAL_SETTLEMENT,
	COMMISSION_REVERSAL,
	COMMISSION_WRITE_OFF

}
