/**
 * Cancelling for exactly the terms shown. The preview's token names them: when it has run out, or the fee is another
 * one by now, the server answers QUOTE_CHANGED and the passenger decides again on the new terms.
 */
import { ApiError } from '@/api/client';
import type { Booking, CancellationPreview } from '@/api/booking-types';
import { outcomeUnknown } from '@/trips/submit';

import { sameMoney } from './quote';

export interface CancelAttempt {
  key: string;
  previewToken: string;
}

export type CancelOutcome =
  | { result: 'cancelled'; booking: Booking }
  | { result: 'termsChanged'; preview: CancellationPreview }
  | { result: 'failed'; error: unknown; attempt: CancelAttempt | null };

export interface CancelPorts {
  newKey(): string;
  send(attempt: CancelAttempt): Promise<Booking>;
  preview(): Promise<CancellationPreview>;
}

const sameTerms = (a: CancellationPreview, b: CancellationPreview) =>
  sameMoney(a.fee, b.fee) && sameMoney(a.refund, b.refund) && a.countsAgainstPassenger === b.countsAgainstPassenger;

export async function cancelBooking(shown: CancellationPreview, pending: CancelAttempt | null, ports: CancelPorts): Promise<CancelOutcome> {
  let attempt = pending ?? { key: ports.newKey(), previewToken: shown.previewToken };
  for (let round = 0; ; round++) {
    try {
      return { result: 'cancelled', booking: await ports.send(attempt) };
    } catch (error) {
      if (outcomeUnknown(error)) return { result: 'failed', error, attempt };
      if (!(error instanceof ApiError && error.code === 'QUOTE_CHANGED') || round > 0) return { result: 'failed', error, attempt: null };
    }
    let preview: CancellationPreview;
    try {
      preview = await ports.preview();
    } catch (error) {
      return { result: 'failed', error, attempt: null };
    }
    if (!sameTerms(shown, preview)) return { result: 'termsChanged', preview };
    // Only the token had run out: the passenger has already agreed to these terms.
    attempt = { key: ports.newKey(), previewToken: preview.previewToken };
  }
}
