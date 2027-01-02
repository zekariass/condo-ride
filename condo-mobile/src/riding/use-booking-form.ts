/**
 * The fare on the screen and sending the booking, or the request to join a ride on its way: both are the same call, and
 * the server decides which it becomes. Used by P07 and P12.
 */
import { useEffect, useEffectEvent, useRef, useState } from 'react';
import * as Crypto from 'expo-crypto';
import { useRouter } from 'expo-router';

import type { Booking, Money, QuoteRequest } from '@/api/booking-types';
import { bookingApi, bookingChanged, bookingKeys } from '@/api/bookings';
import { queryClient } from '@/api/queries';
import { rideSearchStore } from '@/storage/ride-search';
import { useDevParams } from '@/trips/dev-params';

import { book, findBooking, sameBooking, type BookingAttempt } from './book';
import { useSecondsLeft } from './hooks';
import type { PaymentMethod } from './paying';
import { needsConsent, secondsLeft, type HeldQuote } from './quote';

export interface BookingFormInput {
  request: QuoteRequest;
  /** What the screen before, or this one, said it costs. */
  seen: Money | null;
  /** How to pay. An unanswered request keeps its own: see `method` below. */
  method: PaymentMethod;
  /** Sent earlier without an answer, for this ride or another. */
  pending: BookingAttempt | null;
  searchId?: string;
  userId: string;
  /** The ride has left: it will be a request. */
  asking: boolean;
  /** No fare is asked for until then. */
  ready?: boolean;
}

export function useBookingForm({ request, seen, method: chosen, pending, searchId, userId, asking, ready = true }: BookingFormInput) {
  const router = useRouter();
  const dev = useDevParams();
  const repeats = pending !== null && sameBooking(pending.request, request);
  const [attempt, setAttempt] = useState(pending);
  // A request without an answer is repeated with its own quote, so that is the fare to show.
  const [quote, setQuote] = useState<HeldQuote | null>(repeats ? pending.quote : null);
  const [agreed, setAgreed] = useState<Money | null>(repeats ? pending.quote.payable : seen);
  const [failure, setFailure] = useState<{ error: unknown; sent: boolean } | null>(null);
  const [sending, setSending] = useState(false);
  const [quoting, setQuoting] = useState(!repeats);
  const busy = useRef(false);
  const left = useSecondsLeft(quote);

  const unanswered = attempt !== null && sameBooking(attempt.request, request);
  const method = unanswered ? (attempt.paymentMethod ?? 'CASH') : chosen;
  const changed = quote !== null && needsConsent(agreed, quote);

  const readQuote = () => {
    busy.current = true;
    const done = (next: HeldQuote | null, problem: { error: unknown; sent: boolean } | null) => {
      busy.current = false;
      setQuote(next);
      setFailure(problem);
      setQuoting(false);
    };
    bookingApi.quote(request).then(
      (next) => done(next, null),
      (error: unknown) => done(null, { error, sent: false }),
    );
  };
  const askQuote = () => {
    if (busy.current) return;
    setQuoting(true);
    setFailure(null);
    readQuote();
  };

  const finish = (booking: Booking, how: 'now' | 'earlier') => {
    bookingChanged(userId, booking);
    // My rides is what lies under the booking: going back never leads to this form again.
    router.dismissTo('/rides');
    router.push({ pathname: '/riding/booking/[id]', params: { id: booking.id, booked: how, ...(booking.status === 'HELD' ? { pay: 'now' } : {}) } });
  };

  const find = async (wanted: QuoteRequest) => findBooking(await bookingApi.upcoming(), wanted) ?? null;

  const submit = async () => {
    if (!quote || busy.current) return;
    busy.current = true;
    setSending(true);
    setFailure(null);
    const remember = (next: BookingAttempt | null) => {
      setAttempt(next);
      rideSearchStore.setAttempt(userId, next && { ...next, asking });
    };
    // The button says the amount, so pressing it agrees to it.
    setAgreed(quote.payable);
    try {
      const outcome = await book(
        request,
        quote,
        attempt,
        {
          newKey: () => Crypto.randomUUID(),
          remember,
          quote: bookingApi.quote,
          find,
          isExpired: (held) => secondsLeft(held, Date.now()) === 0,
          send: ({ key, request: { blockPickup }, quote: { quoteId }, paymentMethod = 'CASH', searchId: from }) =>
            bookingApi.book({ fareQuoteId: quoteId, ...(blockPickup ? { blockPickup } : {}), paymentMethod, source: 'BROWSE', ...(from ? { searchId: from } : {}) }, key),
        },
        method,
        searchId,
      );
      if (outcome.result === 'booked' || outcome.result === 'earlier') {
        // The form stays busy until the booking's screen has replaced it.
        remember(null);
        finish(outcome.booking, outcome.result === 'earlier' ? 'earlier' : 'now');
        return;
      }
      if (outcome.result === 'fareChanged') setQuote(outcome.quote);
      else {
        setFailure({ error: outcome.error, sent: outcome.attempt !== null });
        // Seats, stops, the cutoff or the vehicle's position may have changed meanwhile.
        void queryClient.invalidateQueries({ queryKey: bookingKeys.rides });
      }
    } catch (error) {
      // The key could not be written to the phone: nothing was sent.
      setFailure({ error, sent: false });
    }
    busy.current = false;
    setSending(false);
  };

  const start = useEffectEvent(() => {
    if (!repeats) {
      if (!quote && !busy.current) readQuote();
      return;
    }
    // Coming back after a lost answer: the server may already have the booking.
    find(request).then(
      (booking) => {
        if (!booking || busy.current) return;
        busy.current = true;
        rideSearchStore.setAttempt(userId, null);
        finish(booking, 'earlier');
      },
      () => undefined,
    );
  });
  const begins = ready || repeats;
  useEffect(() => {
    if (begins) start();
  }, [begins]);

  // A fare that runs out is asked for again; only another amount needs another yes.
  const renews = quote !== null && !unanswered && !sending && !failure;
  const renew = useEffectEvent(askQuote);
  useEffect(() => {
    if (!renews) return;
    const timer = setTimeout(renew, Math.max(0, Date.parse(quote.expiresAt) - Date.now() - quote.offsetMs));
    return () => clearTimeout(timer);
  }, [renews, quote]);

  // Development links: `press=book` books, `press=twice` also repeats a request without an answer or agrees to a new fare.
  const press = useEffectEvent(() => void submit());
  const pressNow = __DEV__ && !!dev.press && !!quote && !sending && !quoting && (dev.press === 'twice' ? !failure || failure.sent : !failure && !changed);
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  return {
    quote,
    left,
    agreed,
    changed,
    unanswered,
    method,
    sending,
    quoting,
    /** What went wrong, or that an earlier try has no answer yet. */
    problem: sending ? null : (failure ?? (unanswered ? { error: null, sent: true } : null)),
    /** A new value: something has just appeared at the top. */
    news: failure ?? (changed ? quote : null),
    submit: () => void submit(),
    askQuote,
  };
}
