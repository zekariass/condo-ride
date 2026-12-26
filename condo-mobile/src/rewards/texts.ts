/** Goals, rewards and ride credit in words. */
import type { CashbackOffer, CreditEntry, DriverAward, FreeJourneys, RewardGoal } from '@/api/rewards';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { addDays } from '@/lib/addis-time';
import { formatDay, formatMoney, isoDateInAddis, type DisplayPrefs, type Language } from '@/lib/format';
import { nameOf } from '@/trips/texts';

const count = (one: string, many: string, n: number) => (n === 1 ? one : interpolate(many, { count: n }));

/** "20 completed trips this week". */
export function goalText({ metric, threshold, period }: Pick<RewardGoal, 'metric' | 'threshold' | 'period'>, m: Messages): string {
  const what = {
    COMPLETED_RIDES: count(m.rewards.tripOne, m.rewards.trips, threshold),
    OCCUPIED_SEATS: count(m.rewards.riderOne, m.rewards.riders, threshold),
    ON_TIME_RIDES: count(m.rewards.onTimeOne, m.rewards.onTime, threshold),
  }[metric];
  const template = { WEEKLY: m.rewards.thisWeek, MONTHLY: m.rewards.thisMonth, WHOLE: null }[period];
  return template ? interpolate(template, { goal: what }) : what;
}

/** Which trips count; empty when all do. */
export function conditions(goal: Pick<RewardGoal, 'minRiders' | 'peakOnly' | 'routes' | 'vehicleCategories'>, m: Messages): string {
  return [
    goal.minRiders > 1 ? interpolate(m.rewards.minRiders, { count: goal.minRiders }) : null,
    goal.peakOnly ? m.rewards.peakOnly : null,
    goal.routes.length > 0 ? interpolate(m.rewards.onlyRoutes, { routes: goal.routes.map(({ code }) => code).join(', ') }) : null,
  ]
    .filter(Boolean)
    .join(' · ');
}

export function journeysText(n: number, m: Messages): string {
  return count(m.rewards.journeyOne, m.rewards.journeys, n);
}

export function offerText({ reward }: Pick<RewardGoal, 'reward'>, m: Messages, language: Language): string {
  return reward.amount ? formatMoney(reward.amount, language) : count(m.rewards.freeOne, m.rewards.free, reward.freeJourneys ?? 0);
}

export function awardText({ amount, freeJourneys }: Pick<DriverAward, 'amount' | 'freeJourneys'>, m: Messages, language: Language): string {
  return amount ? formatMoney(amount, language) : journeysText(freeJourneys ?? 0, m);
}

/** What became of a reward, when it is not simply there. */
export function awardState({ status }: Pick<DriverAward, 'status'>, m: Messages): string | null {
  return { PAID: null, ACTIVE: null, USED: m.rewards.used, EXPIRED: m.rewards.expired, TAKEN_BACK: m.rewards.takenBack }[status] ?? null;
}

/** All journeys that are left, whichever programme they are from. */
export const journeysLeft = (all: Pick<FreeJourneys, 'left'>[]) => all.reduce((sum, { left }) => sum + left, 0);

/** The last day something can still be used: it ends at that instant, which may be midnight. */
export const lastDay = (expiresAt: string) => isoDateInAddis(new Date(Date.parse(expiresAt) - 1));

/** A day that has been: "Today", "Yesterday" or the date. */
export function pastDay(at: string, now: Date, m: Messages, prefs: DisplayPrefs): string {
  const [day, today] = [isoDateInAddis(at), isoDateInAddis(now)];
  return day === today ? m.trips.today : day === addDays(today, -1) ? m.messages.yesterday : formatDay(day, prefs);
}

// ------------------------------------------------------------------------------------------------ passengers

export function creditName(type: CreditEntry['type'], m: Messages): string {
  return m.credit.type[type] ?? m.credit.other;
}

const LESS: CreditEntry['type'][] = ['USED', 'EXPIRED', 'TAKEN_BACK'];

export function creditAmount({ type, amount }: Pick<CreditEntry, 'type' | 'amount'>, language: Language): { text: string; more: boolean } {
  const more = !LESS.includes(type);
  return { more, text: more ? `+${formatMoney(amount, language)}` : formatMoney({ ...amount, amountMinor: -amount.amountMinor }, language) };
}

/** "10% of the fare back, up to ETB 15 each ride". */
export function offerLine(offer: CashbackOffer, m: Messages, language: Language): string {
  const amount = formatMoney(offer.amount ?? offer.maxAmount ?? { amountMinor: 0, currency: 'ETB' }, language);
  return offer.amount ? interpolate(m.credit.offerAmount, { amount }) : interpolate(m.credit.offerPercent, { percent: offer.percent ?? 0, amount });
}

export function offerLimits(offer: Pick<CashbackOffer, 'peakOnly' | 'routes' | 'endsOn'>, m: Messages, prefs: DisplayPrefs): string {
  return [
    offer.peakOnly ? m.credit.peakOnly : null,
    offer.routes.length > 0 ? offer.routes.map((route) => `${route.code} ${nameOf(route, prefs.language)}`).join(', ') : null,
    offer.endsOn ? interpolate(m.rewards.until, { day: formatDay(offer.endsOn, prefs) }) : null,
  ]
    .filter(Boolean)
    .join(' · ');
}

/** What people type: without the word in front, in small letters, with spaces. The server knows which exist. */
export function cleanCode(typed: string): string {
  return typed.trim().toUpperCase().replace(/[\s–—]+/g, '-');
}
