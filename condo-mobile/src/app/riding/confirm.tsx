import { useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import type { Money, QuoteRequest, RideDetails } from '@/api/booking-types';
import { useRideDetails, useUserId } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { JoinNote, Section } from '@/components/riding/parts';
import { Divider, KeyValue, Overline } from '@/components/trips/parts';
import { AppText, Button, Card, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, isoDateInAddis } from '@/lib/format';
import { isOnTheWay } from '@/riding/join';
import { bookingRefusal, conditionText, fareLineName, freeUntilText, seatsText } from '@/riding/texts';
import { useBookingForm, type BookingFormInput } from '@/riding/use-booking-form';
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

function Confirm({ request, ride, seen, pending, searchId, userId }: Pick<BookingFormInput, 'request' | 'seen' | 'pending' | 'searchId' | 'userId'> & { ride?: RideDetails }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  // The ride may have left since its fare was looked at: then this asks the driver instead of booking.
  const asking = ride ? isOnTheWay(ride) : !!pending?.asking;
  const form = useBookingForm({ request, seen, pending, searchId, userId, asking });
  const { quote, left, agreed, changed, unanswered, sending, quoting, problem, submit, askQuote } = form;
  const refusal = problem ? bookingRefusal(problem.error, problem.sent, m, asking) : null;
  const money = (value: Money) => formatMoney(value, language);
  const condition = ride?.conditionalDeparture ? conditionText(ride.conditionalDeparture, m, i18n) : null;

  const footer = !quote && !refusal ? (
    <Button variant="secondary" label={m.riding.gettingFare} loading />
  ) : refusal?.help === 'rides' ? (
    <Button variant="secondary" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
  ) : refusal?.help === 'booking' ? (
    <Button variant="secondary" label={m.riding.seeBookings} onPress={() => router.dismissTo('/rides')} />
  ) : refusal ? (
    <Button variant="secondary" label={m.common.retry} loading={quoting} onPress={() => (quote ? submit() : askQuote())} />
  ) : quote && changed ? (
    <>
      <Button variant="secondary" label={interpolate(asking ? m.join.agree : m.riding.agreeAndBook, { amount: money(quote.payable) })} loading={sending || quoting} onPress={submit} />
      <Button variant="soft" label={asking ? m.join.doNotAsk : m.riding.doNotBook} disabled={sending} onPress={() => (router.canGoBack() ? router.back() : router.replace('/'))} />
    </>
  ) : quote ? (
    <Button variant="secondary" label={interpolate(asking ? m.join.button : m.riding.bookAndPay, { amount: money(quote.payable) })} loading={sending || quoting} onPress={submit} />
  ) : null;

  return (
    <StepScreen title={asking ? m.join.askTitle : m.riding.confirmTitle} topOn={form.news} footer={footer}>
      {refusal ? <Notice tone={refusal.tone} icon={refusal.icon} title={refusal.title} body={refusal.body} /> : null}
      {quote && changed && agreed && !refusal ? (
        <Notice tone="warning" title={m.riding.fareChangedTitle} body={interpolate(asking ? m.join.fareChangedBody : m.riding.fareChangedBody, { before: money(agreed), now: money(quote.payable) })} />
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

      {condition && !asking ? <Notice tone="warning" title={condition.title} body={`${condition.body} ${m.riding.conditionNoCharge}`} /> : null}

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

      {asking ? <JoinNote name={ride?.driver.firstName} /> : ride ? (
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
