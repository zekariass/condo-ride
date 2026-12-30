/** What speaks for a found ride and what is different from what was asked for, as a short pill (API specification §3.3). */
import type { SmartResult } from '@/api/alert-types';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatMoney, type Language } from '@/lib/format';

export interface Pill {
  label: string;
  tone: 'success' | 'amber';
}

type Ride = Pick<SmartResult, 'reasons' | 'tradeOffs' | 'conditionalDeparture' | 'enRoute' | 'farePerSeat'>;

/**
 * One on a card, so that the time, the price and the way stay what is read first. What is different from what was asked for
 * comes before praise. Codes this version does not know are left out. `anyTime`: no time was asked for, or a whole window,
 * so "later" and "earlier" would mean nothing.
 */
export function pillOf(ride: Ride, m: Messages, language: Language, anyTime = false): Pill | undefined {
  const differences = (ride.tradeOffs ?? []).filter((code) => !anyTime || !/^(LEAVES|ARRIVES)_/.test(code)).flatMap((code): Pill[] => pill(tradeOffText(code, ride, m, language), 'amber'));
  return differences[0] ?? ride.reasons.flatMap((code) => pill(reasonText(code, m), 'success'))[0];
}

const pill = (label: string | null, tone: Pill['tone']): Pill[] => (label ? [{ label, tone }] : []);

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
  // The card has a line of its own for these, and one for the walk.
  if (code === 'NEEDS_DRIVER_APPROVAL') return ride.enRoute ? null : m.join.ask;
  const [, before, digits, after] = /^(LEAVES|ARRIVES|COSTS|ONLY_WITH)_(\d+)_(MIN_EARLIER|MIN_LATER|MORE|RIDERS)$/.exec(code) ?? [];
  const count = Number(digits);
  switch (`${before} ${after}`) {
    case 'LEAVES MIN_EARLIER':
      return interpolate(m.pills.leavesEarlier, { minutes: count });
    case 'LEAVES MIN_LATER':
      return interpolate(m.pills.leavesLater, { minutes: count });
    case 'ARRIVES MIN_EARLIER':
      return interpolate(m.pills.arrivesEarlier, { minutes: count });
    case 'COSTS MORE':
      return interpolate(m.pills.costsMore, { amount: formatMoney({ amountMinor: count, currency: ride.farePerSeat.currency }, language) });
    case 'ONLY_WITH RIDERS':
      return ride.conditionalDeparture ? null : interpolate(m.pills.onlyWith, { count });
    default:
      return null;
  }
}
