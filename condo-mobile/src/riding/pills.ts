/** What speaks for a found ride and what is different from what was asked for, as short pills (API specification §3.3). */
import type { SmartResult } from '@/api/alert-types';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatMoney, type Language } from '@/lib/format';

import { walkMinutes } from './texts';

export interface Pill {
  label: string;
  tone: 'success' | 'amber';
}

const MAX = 3;

type Ride = Pick<SmartResult, 'reasons' | 'tradeOffs' | 'conditionalDeparture' | 'enRoute' | 'farePerSeat'>;

/**
 * At most three on a card, counting the one that the card itself has about a condition. What is different is never crowded
 * out by praise: when there are both, praise may only take what the trade-offs leave, and one place at least. Codes this
 * version does not know are left out. `anyTime`: no time was asked for, or a whole window, so "later" and "earlier" would
 * mean nothing.
 */
export function pillsOf(ride: Ride, m: Messages, language: Language, anyTime = false): Pill[] {
  const max = ride.conditionalDeparture ? MAX - 1 : MAX;
  const reasons = ride.reasons.flatMap((code) => reasonText(code, m) ?? []);
  const tradeOffs = (ride.tradeOffs ?? []).filter((code) => !anyTime || !/^(LEAVES|ARRIVES)_/.test(code)).flatMap((code) => tradeOffText(code, ride, m, language) ?? []);
  const differences = tradeOffs.slice(0, reasons.length > 0 ? max - 1 : max);
  return [
    ...reasons.slice(0, max - differences.length).map((label): Pill => ({ label, tone: 'success' })),
    ...differences.map((label): Pill => ({ label, tone: 'amber' })),
  ];
}

/** Not here: that it fits the window (every result does) and a short walk (the card says it at the stop). */
function reasonText(code: string, m: Messages): string | null {
  switch (code) {
    case 'BEST_MATCH':
      return m.pills.best;
    case 'CHEAPEST':
      return m.pills.cheapest;
    case 'RELIABLE_DRIVER':
      return m.pills.reliable;
    case 'FILLS_MINIMUM':
      return m.pills.fillsMinimum;
    default:
      return null;
  }
}

function tradeOffText(code: string, ride: Ride, m: Messages, language: Language): string | null {
  // The card has a line of its own for both of these.
  if (code === 'NEEDS_DRIVER_APPROVAL') return ride.enRoute ? null : m.join.ask;
  const [, before, digits, after] = /^(LEAVES|ARRIVES|WALK|COSTS|ONLY_WITH)_(\d+)_?(MIN_EARLIER|MIN_LATER|M|MORE|RIDERS)$/.exec(code) ?? [];
  const count = Number(digits);
  switch (`${before} ${after}`) {
    case 'LEAVES MIN_EARLIER':
      return interpolate(m.pills.leavesEarlier, { minutes: count });
    case 'LEAVES MIN_LATER':
      return interpolate(m.pills.leavesLater, { minutes: count });
    case 'ARRIVES MIN_EARLIER':
      return interpolate(m.pills.arrivesEarlier, { minutes: count });
    case 'WALK M':
      return interpolate(m.pills.walk, { minutes: walkMinutes(count) });
    case 'COSTS MORE':
      return interpolate(m.pills.costsMore, { amount: formatMoney({ amountMinor: count, currency: ride.farePerSeat.currency }, language) });
    case 'ONLY_WITH RIDERS':
      return ride.conditionalDeparture ? null : interpolate(m.pills.onlyWith, { count });
    default:
      return null;
  }
}
