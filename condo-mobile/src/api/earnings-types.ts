/** Names for the generated schemas of a driver's money (`npm run api:types`). */
import type { components } from './schema';

type Schemas = components['schemas'];

/** `days` is complete, with zeros. `net` is `fares` without `commission`. */
export type DriverEarnings = Schemas['DriverEarnings'];
export type EarningsPeriod = DriverEarnings['period'];
export type EarningsDay = DriverEarnings['days'][number];

/** `payTo` is empty when no account is configured: the driver has to ask Condo Ride. */
export type DriverWallet = Schemas['DriverWallet'];
/** `warning`: from `warningAtPercent` of either limit. */
export type CashEligibility = DriverWallet['cashEligibility'];
export type PayToAccount = DriverWallet['payTo'][number];

export type Liability = Schemas['DriverLiability'];

/** `amount` is always positive; the type says which way it goes. */
export type WalletTransaction = Schemas['DriverWalletTransaction'];
export type TransactionType = WalletTransaction['type'];

/** `owedForThisRide`: after what the prepaid balance paid at once. */
export type CommissionStatus = Schemas['RideCommissionStatus'];

/** Without `commissionStatus`: completed before M4 and still kept on this phone. */
export type RideCompletion = Omit<Schemas['RideCompletion'], 'commissionStatus'> & { commissionStatus?: CommissionStatus | null };
