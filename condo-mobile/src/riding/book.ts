/**
 * Booking exactly once, for exactly the fare agreed to. As in src/trips/submit.ts, the idempotency key is on the phone
 * before the request leaves and is used again, with the same quote, until the server has answered.
 */
import { ApiError } from '@/api/client';
import type { Booking, Money, QuoteRequest } from '@/api/booking-types';
import { outcomeUnknown } from '@/trips/submit';

import { sameBlock } from './block';
import type { PaymentMethod } from './paying';
import { needsConsent, type HeldQuote } from './quote';

/** Statuses that hold a seat: a passenger has at most one of these per ride. */
export const ACTIVE_STATUSES: readonly Booking['status'][] = ['HELD', 'PENDING_DRIVER_APPROVAL', 'CONFIRMED', 'BOARDED'];

export interface BookingAttempt {
  key: string;
  request: QuoteRequest;
  quote: HeldQuote;
  /** Absent in one that an older version of the app has left: cash. */
  paymentMethod?: PaymentMethod;
  searchId?: string;
  /** To join a ride on its way: said as a request, not as a booking, while its answer is unknown. */
  asking?: boolean;
}

export type BookingOutcome =
  | { result: 'booked'; booking: Booking }
  /** An earlier try whose answer was lost had worked: nothing new was sent. */
  | { result: 'earlier'; booking: Booking }
  /** Nothing was booked: the passenger has to agree to the new fare first. */
  | { result: 'fareChanged'; quote: HeldQuote }
  /** `attempt` stays when the outcome is unknown and the same key has to be used again. */
  | { result: 'failed'; error: unknown; attempt: BookingAttempt | null };

export interface BookingPorts {
  newKey(): string;
  /** Durable: returns once it survives the app being closed. Null forgets it. */
  remember(attempt: BookingAttempt | null): void;
  send(attempt: BookingAttempt): Promise<Booking>;
  quote(request: QuoteRequest): Promise<HeldQuote>;
  find(request: QuoteRequest): Promise<Booking | null>;
  isExpired(quote: HeldQuote): boolean;
}

export function sameBooking(a: QuoteRequest, b: QuoteRequest): boolean {
  return a.rideId === b.rideId && a.pickupPlaceId === b.pickupPlaceId && a.dropoffPlaceId === b.dropoffPlaceId && a.seats === b.seats && sameBlock(a.blockPickup, b.blockPickup);
}

/** `shown` is the quote on the screen: pressing the button agreed to its amount. */
export async function book(
  request: QuoteRequest,
  shown: HeldQuote,
  pending: BookingAttempt | null,
  ports: BookingPorts,
  paymentMethod: PaymentMethod,
  searchId?: string,
): Promise<BookingOutcome> {
  if (pending && !sameBooking(pending.request, request)) {
    try {
      const booking = await ports.find(pending.request);
      if (booking) return { result: 'earlier', booking };
    } catch (error) {
      return { result: 'failed', error, attempt: pending };
    }
  }
  const repeated = pending && sameBooking(pending.request, request) ? pending : null;
  const agreed: Money = (repeated?.quote ?? shown).payable;
  let quote = repeated?.quote ?? shown;
  let attempt = repeated;

  // Twice at most: once with what is on the screen, once more when that quote had run out for the same amount.
  for (let round = 0; ; round++) {
    // An unanswered request is repeated as it was, also with an old quote: the server may already have booked it.
    if (!attempt) {
      if (round > 0 || ports.isExpired(quote)) {
        try {
          quote = await ports.quote(request);
        } catch (error) {
          return { result: 'failed', error, attempt: null };
        }
        if (needsConsent(agreed, quote)) return { result: 'fareChanged', quote };
      }
      attempt = { key: ports.newKey(), request, quote, paymentMethod, ...(searchId ? { searchId } : {}) };
    }
    ports.remember(attempt);
    try {
      return { result: 'booked', booking: await ports.send(attempt) };
    } catch (error) {
      if (outcomeUnknown(error)) return { result: 'failed', error, attempt };
      // A refusal is an answer: nothing was booked with this key, and the next try needs a new one.
      ports.remember(null);
      attempt = null;
      const expired = error instanceof ApiError && error.code === 'QUOTE_EXPIRED';
      if (!expired || round > 0) return { result: 'failed', error, attempt: null };
    }
  }
}

/** The booking a request made. */
export function findBooking(bookings: Booking[], request: QuoteRequest): Booking | undefined {
  return bookings.find(
    (booking) =>
      ACTIVE_STATUSES.includes(booking.status) &&
      booking.ride.id === request.rideId &&
      booking.pickup.placeId === request.pickupPlaceId &&
      booking.dropoff.placeId === request.dropoffPlaceId &&
      booking.seats === request.seats,
  );
}
