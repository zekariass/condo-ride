/** Where the driver stands against the two limits for unpaid commission (payments document §8.1). The server decides; this only says how to show it. */
import type { CashEligibility, TransactionType } from '@/api/earnings-types';

/** `paused`: no new cash bookings. `allowed`: they go on, although a limit is reached or near, until `overrideUntil`. */
export type Standing = 'paused' | 'allowed' | 'near' | 'fine';

export function standingOf({ eligible, warning, reason, overrideUntil, ...limits }: CashEligibility): Standing {
  if (!eligible) return 'paused';
  const full = !!reason || limitsOf(limits).some(({ level }) => level === 'full');
  if (overrideUntil && (warning || full)) return 'allowed';
  return warning || full ? 'near' : 'fine';
}

export interface Limit {
  /** 0–1, never more than the whole bar. */
  share: number;
  level: 'fine' | 'near' | 'full';
}

type Limits = Pick<CashEligibility, 'unsettledRides' | 'maxRides' | 'outstanding' | 'maxOutstanding' | 'warningAtPercent'>;

export function limitsOf(e: Limits): [rides: Limit, amount: Limit] {
  const limit = (used: number, max: number): Limit => ({
    share: max > 0 ? Math.min(1, Math.max(0, used / max)) : 1,
    level: used >= max ? 'full' : used * 100 >= max * e.warningAtPercent ? 'near' : 'fine',
  });
  return [limit(e.unsettledRides, e.maxRides), limit(e.outstanding.amountMinor, e.maxOutstanding.amountMinor)];
}

/** What it does to the commission owed: more, less, or nothing (fares paid online, the rest of a payment and rewards are the driver's own). */
export function effectOf(type: TransactionType): 1 | -1 | 0 {
  switch (type) {
    case 'COMMISSION':
      return 1;
    case 'TO_PREPAID':
    case 'FARES':
    case 'REWARD':
    case 'REWARD_TAKEN_BACK':
      return 0;
    default:
      return -1;
  }
}
