/** Earnings and commission in words. */
import type { CashEligibility, WalletTransaction } from '@/api/earnings-types';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatDate, formatMoney, formatTime, type DisplayPrefs, type Language, type Money } from '@/lib/format';

import { effectOf } from './standing';

export const less = (money: Money): Money => ({ ...money, amountMinor: -money.amountMinor });

export function whenText(instant: string, prefs: DisplayPrefs): string {
  return `${formatDate(instant, prefs)}, ${formatTime(instant, prefs)}`;
}

export function limitText(e: Pick<CashEligibility, 'maxRides' | 'maxOutstanding'>, template: string, language: Language): string {
  return interpolate(template, { rides: e.maxRides, amount: formatMoney(e.maxOutstanding, language) });
}

export function transactionName({ type, routeCode }: Pick<WalletTransaction, 'type' | 'routeCode'>, m: Messages): string {
  const name = {
    COMMISSION: m.money.typeCommission,
    PAYMENT: m.money.typePayment,
    FROM_PREPAID: m.money.typeFromPrepaid,
    TO_PREPAID: m.money.typeToPrepaid,
    CORRECTION: m.money.typeCorrection,
    WRITE_OFF: m.money.typeWriteOff,
    FROM_EARNINGS: m.money.typeFromEarnings,
    FARES: m.money.typeFares,
    REWARD: m.money.typeReward,
    REWARD_TAKEN_BACK: m.money.typeRewardBack,
    // A type this version does not know.
  }[type] ?? m.money.typeOther;
  return routeCode ? `${name} · ${routeCode}` : name;
}

/** With the sign it has for the commission owed. */
export function transactionAmount({ type, amount }: Pick<WalletTransaction, 'type' | 'amount'>, language: Language): string {
  const effect = effectOf(type);
  return effect === 1 ? `+${formatMoney(amount, language)}` : formatMoney(effect === -1 ? less(amount) : amount, language);
}
