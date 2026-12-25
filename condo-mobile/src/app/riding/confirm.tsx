import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useLocalSearchParams, useRouter } from 'expo-router';

import type { Booking, Money, QuoteRequest, RideDetails } from '@/api/booking-types';
import { bookingApi, bookingChanged, bookingKeys, useRideDetails, useUserId } from '@/api/bookings';
import { queryClient } from '@/api/queries';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { Section } from '@/components/riding/parts';
import { Divider, KeyValue, Overline } from '@/components/trips/parts';
import { AppText, Button, Card, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, isoDateInAddis } from '@/lib/format';
import { book, findBooking, sameBooking, type BookingAttempt } from '@/riding/book';
import { useSecondsLeft } from '@/riding/hooks';
import { needsConsent, secondsLeft, type HeldQuote } from '@/riding/quote';
import { bookingRefusal, conditionText, fareLineName, freeUntilText, seatsText } from '@/riding/texts';
import { formatCountdown } from '@/session/sign-in-flow';
import { rideSearchStore } from '@/storage/ride-search';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useNow } from '@/trips/hooks';
import { dayText } from '@/trips/texts';

type Params = { rideId?: string; pickup?: string; dropoff?: string; seats?: string; seen?: string; searchId?: string };

/** P07 The fare, held for some minutes, and the booking itself (Figma 17:247, 78:49, 78:120, 78:193). */
export default function ConfirmScreen() {
  const { m } = useI18n();
  const params = useLocalSearchParams<Params>();
  const dev = useDevParams();
  const userId = useUserId();
  // Opened without a ride: the booking whose answer never came.
  const [pending] = useState(() => (userId ? rideSearchStore.attempt(userId) : null));
  const request: QuoteRequest | null =
    params.rideId && params.pickup && params.dropoff
      ? { rideId: params.rideId, pickupPlaceId: params.pickup, dropoffPlaceId: params.dropoff, seats: Number(params.seats) || 1 }
      : (pending?.request ?? null);
  const ride = useRideDetails(request?.rideId ?? '', {
    pickupPlaceId: request?.pickupPlaceId,
    dropoffPlaceId: request?.dropoffPlaceId,
    seats: request?.seats,
  });
  if (!request || !userId) {
    return (
      <StepScreen title={m.riding.confirmTitle}>
        <Notice tone="warning" title={m.riding.unavailableTitle} body={m.riding.unavailableBody} />
      </StepScreen>
    );
  }
  const seen: Money | null = params.seen ? { amountMinor: Number(params.seen), currency: 'ETB' } : null;
  return <Confirm key={dev.link} request={request} ride={ride.data} seen={seen} pending={pending} searchId={params.searchId} userId={userId} />;
}

function Confirm({ request, ride, seen, pending, searchId, userId }: {
  request: QuoteRequest;
  ride?: RideDetails;
  /** What the ride's screen said it costs. */
  seen: Money | null;
  /** Sent earlier without an answer, for this ride or another. */
  pending: BookingAttempt | null;
  searchId?: string;
  userId: string;
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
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
    router.push({ pathname: '/riding/booking/[id]', params: { id: booking.id, booked: how } });
  };

  const find = async (wanted: QuoteRequest) => findBooking(await bookingApi.upcoming(), wanted) ?? null;

  const submit = async () => {
    if (!quote || busy.current) return;
    busy.current = true;
    setSending(true);
    setFailure(null);
    const remember = (next: BookingAttempt | null) => {
      setAttempt(next);
      rideSearchStore.setAttempt(userId, next);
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
          send: ({ key, quote: { quoteId }, searchId: from }) =>
            bookingApi.book({ fareQuoteId: quoteId, paymentMethod: 'CASH', source: 'BROWSE', ...(from ? { searchId: from } : {}) }, key),
        },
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
        // Seats, stops or the cutoff may have changed meanwhile.
        void queryClient.invalidateQueries({ queryKey: bookingKeys.rides });
      }
    } catch (error) {
      // The key could not be written to the phone: nothing was sent.
      setFailure({ error, sent: false });
    }
    busy.current = false;
    setSending(false);
  };

  // Coming back after a lost answer: the server may already have the booking.
  const start = useEffectEvent(() => {
    if (!repeats) return readQuote();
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
  useEffect(() => start(), []);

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

  const shown = sending ? null : (failure ?? (unanswered ? { error: null, sent: true } : null));
  const refusal = shown ? bookingRefusal(shown.error, shown.sent, m) : null;
  const money = (value: Money) => formatMoney(value, language);
  const condition = ride?.conditionalDeparture ? conditionText(ride.conditionalDeparture, m, i18n) : null;

  const footer = !quote && !refusal ? (
    <Button variant="secondary" label={m.riding.gettingFare} loading />
  ) : refusal?.help === 'rides' ? (
    <Button variant="secondary" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
  ) : refusal?.help === 'booking' ? (
    <Button variant="secondary" label={m.riding.seeBookings} onPress={() => router.dismissTo('/rides')} />
  ) : refusal ? (
    <Button variant="secondary" label={m.common.retry} loading={quoting} onPress={() => (quote ? void submit() : askQuote())} />
  ) : quote && changed ? (
    <>
      <Button variant="secondary" label={interpolate(m.riding.agreeAndBook, { amount: money(quote.payable) })} loading={sending || quoting} onPress={() => void submit()} />
      <Button variant="soft" label={m.riding.doNotBook} disabled={sending} onPress={() => (router.canGoBack() ? router.back() : router.replace('/'))} />
    </>
  ) : quote ? (
    <Button variant="secondary" label={interpolate(m.riding.bookAndPay, { amount: money(quote.payable) })} loading={sending || quoting} onPress={() => void submit()} />
  ) : null;

  return (
    <StepScreen title={m.riding.confirmTitle} topOn={failure ?? (changed ? quote : null)} footer={footer}>
      {refusal ? <Notice tone={refusal.tone} icon={refusal.icon} title={refusal.title} body={refusal.body} /> : null}
      {changed && agreed && !refusal ? (
        <Notice tone="warning" title={m.riding.fareChangedTitle} body={interpolate(m.riding.fareChangedBody, { before: money(agreed), now: money(quote.payable) })} />
      ) : null}

      <Card style={styles.card}>
        {ride ? (
          <>
            <View style={styles.row}>
              <AppText variant="captionStrong" color={colors.teal} style={styles.flex}>
                {dayText(isoDateInAddis(ride.pickup.at), now, m, i18n)}
              </AppText>
              <AppText variant="caption" color={colors.gray}>
                {seatsText(request.seats, m)}
              </AppText>
            </View>
            <Section from={ride.pickup} to={ride.dropoff} />
          </>
        ) : (
          <Loading />
        )}
      </Card>

      {condition ? <Notice tone="warning" title={condition.title} body={`${condition.body} ${m.riding.conditionNoCharge}`} /> : null}

      <Card style={styles.card}>
        <Overline>{m.trips.payment}</Overline>
        <View style={styles.row} accessible>
          <Icon name="cash" size={24} color={colors.success} />
          <View style={styles.flex}>
            <AppText variant="bodyStrong">{m.riding.cash}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {m.trips.cashHelp}
            </AppText>
          </View>
        </View>
      </Card>

      {quote ? (
        <Card style={styles.card}>
          <View style={styles.row}>
            <View style={styles.flex}>
              <Overline>{m.riding.farePerSeat}</Overline>
            </View>
            {!unanswered && left !== null ? <StatusPill tone={left < 60 ? 'amber' : 'teal'} label={interpolate(m.riding.heldFor, { time: formatCountdown(left) })} /> : null}
          </View>
          {quote.lines.map((line) => (
            <KeyValue key={line.code} label={fareLineName(line.code, m)} value={money(line.amount)} />
          ))}
          {request.seats > 1 ? <KeyValue label={`${request.seats} × ${money(quote.farePerSeat)}`} value={money(quote.total)} /> : null}
          {quote.platformDiscount.amountMinor > 0 ? (
            <KeyValue label={m.riding.discount} value={money({ ...quote.platformDiscount, amountMinor: -quote.platformDiscount.amountMinor })} />
          ) : null}
          {quote.tax.amountMinor > 0 ? <KeyValue label={m.riding.tax} value={money(quote.tax)} /> : null}
          <Divider />
          <KeyValue strong label={m.riding.youPay} value={money(quote.payable)} />
        </Card>
      ) : null}

      {ride ? (
        <Notice
          body={[
            freeUntilText(ride.pickup.at, ride.cancellationPolicy.freeUntilMinutes, now, m, i18n),
            ride.cancellationPolicy.cashFree ? m.riding.cashNoFee : interpolate(m.riding.feeAfter, { percent: ride.cancellationPolicy.feePercent }),
            m.riding.beOnTime,
          ].join(' ')}
        />
      ) : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
});
