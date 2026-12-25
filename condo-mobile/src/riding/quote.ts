/**
 * How long a fare is held, and when the passenger has to agree again. The fare charged is always the quote's
 * (API specification §3.5), so a booking is only sent for an amount the passenger has seen and pressed.
 */
import type { FareQuote, Money } from '@/api/booking-types';

/** A quote with the server's clock minus this phone's when it arrived. */
export interface HeldQuote extends FareQuote {
  offsetMs: number;
}

/** Whole seconds left on the server's clock; 0 once it has expired. A wrong phone clock does not matter. */
export function secondsLeft(quote: Pick<HeldQuote, 'expiresAt' | 'offsetMs'>, nowMs: number): number {
  return Math.max(0, Math.floor((Date.parse(quote.expiresAt) - nowMs - quote.offsetMs) / 1000));
}

export function sameMoney(a: Money, b: Money): boolean {
  return a.amountMinor === b.amountMinor && a.currency === b.currency;
}

/** Cheaper needs a yes too: nobody should be charged another amount than the one on the button. */
export function needsConsent(agreed: Money | null, quote: Pick<FareQuote, 'payable'>): boolean {
  return agreed !== null && !sameMoney(agreed, quote.payable);
}
