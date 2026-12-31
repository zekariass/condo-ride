import { useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import type { Money, QuoteRequest, RideDetails } from '@/api/booking-types';
import { useRideDetails, useUserId } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { Hint } from '@/components/riding/sheet-parts';
import { Divider, KeyValue } from '@/components/trips/parts';
import { AppText, Button, Card, Icon, Radio, RouteLine, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { atBlock, blockOf } from '@/riding/block';
import { isOnTheWay } from '@/riding/join';
import { bookingRefusal, conditionText, fareLineName, freeUntilText, seatsText } from '@/riding/texts';
import { useBookingForm, type BookingFormInput } from '@/riding/use-booking-form';
import { formatCountdown } from '@/session/sign-in-flow';
import { rideSearchStore } from '@/storage/ride-search';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useNow } from '@/trips/hooks';
import { dayAndDate, nameOf } from '@/trips/texts';

type Params = { rideId?: string; pickup?: string; dropoff?: string; seats?: string; seen?: string; searchId?: string; block?: string; blockLat?: string; blockLng?: string };

/** P07 The fare, held for some minutes, and the booking itself (Figma 17:247, 78:49, 78:120, 78:193). */
export default function ConfirmScreen() {
  const { m } = useI18n();
  const params = useLocalSearchParams<Params>();
  const dev = useDevParams();
  const userId = useUserId();
  // Opened without a ride: the booking whose answer never came.
  const [pending] = useState(() => (userId ? rideSearchStore.attempt(userId) : null));
  const block = blockOf(params);
  const request: QuoteRequest | null =
    params.rideId && params.pickup && params.dropoff
      ? { rideId: params.rideId, pickupPlaceId: params.pickup, dropoffPlaceId: params.dropoff, seats: Number(params.seats) || 1, ...(block ? { blockPickup: block } : {}) }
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
  return <Confirm key={`${dev.link ?? ''} ${request.blockPickup ? 'block' : 'stop'}`} request={request} ride={ride.data} seen={seen} pending={pending} searchId={params.searchId} userId={userId} />;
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
  const block = request.blockPickup;
  const offered = ride?.blockPickup;
  // At the block, before the stop.
  const pickupAt = (block && (quote?.pickupAt ?? (ride && offered ? atBlock(ride.pickup.at, offered) : null))) || ride?.pickup.at;
  const condition = ride?.conditionalDeparture ? conditionText(ride.conditionalDeparture, m, i18n) : null;

  const footer = !quote && !refusal ? (
    <Button variant="secondary" label={m.riding.gettingFare} loading />
  ) : refusal?.help === 'rides' ? (
    <Button variant="secondary" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
  ) : refusal?.help === 'booking' ? (
    <Button variant="secondary" label={m.riding.seeBookings} onPress={() => router.dismissTo('/rides')} />
  ) : refusal?.help === 'stop' ? (
    // The same ride and seats, with the fare of the stop: nothing is booked until they press again.
    <Button variant="secondary" label={m.riding.stopInstead} onPress={() => router.setParams({ block: undefined, blockLat: undefined, blockLng: undefined, seen: undefined })} />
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
        {ride && pickupAt ? (
          <>
            <View style={styles.row}>
              <Icon name="calendar" size={16} color={colors.teal} />
              <AppText variant="captionStrong" color={colors.teal} style={styles.flex}>
                {dayAndDate(isoDateInAddis(pickupAt), now, m, i18n)}
              </AppText>
              <AppText variant="caption" color={colors.gray}>
                {seatsText(request.seats, m)}
              </AppText>
            </View>
            <RouteLine from={block?.label ?? nameOf(ride.pickup, language)} to={nameOf(ride.dropoff, language)} times={[formatTime(pickupAt, i18n), formatTime(ride.dropoff.at, i18n)]} />
          </>
        ) : (
          <Loading />
        )}
      </Card>

      {condition && !asking ? <Notice tone="warning" title={condition.title} body={`${condition.body} ${m.riding.conditionNoCharge}`} /> : null}

      <Card style={styles.card}>
        <AppText variant="subhead" accessibilityRole="header">
          {m.riding.payHow}
        </AppText>
        <View style={styles.pay} accessible accessibilityRole="radio" accessibilityState={{ selected: true }}>
          <View style={styles.cash}>
            <Icon name="cash" size={20} color={colors.white} />
          </View>
          <View style={styles.flex}>
            <AppText variant="labelStrong">{m.riding.cash}</AppText>
            <AppText variant="small" color={colors.gray}>
              {m.riding.payOnBoard}
            </AppText>
          </View>
          <Radio on />
        </View>
      </Card>

      {quote ? (
        <Card style={styles.fare}>
          <View style={styles.row}>
            <AppText variant="subhead" accessibilityRole="header" style={styles.flex}>
              {request.seats > 1 ? m.riding.farePerSeat : m.riding.fare}
            </AppText>
            {!unanswered && left !== null ? <StatusPill tone={left < 60 ? 'amber' : 'teal'} label={interpolate(m.riding.heldFor, { time: formatCountdown(left) })} /> : null}
          </View>
          {quote.lines.map((line) => (
            <KeyValue key={line.code} label={fareLineName(line.code, m)} value={money(line.amount)} />
          ))}
          {request.seats > 1 ? <KeyValue label={`${request.seats} × ${money(quote.farePerSeat)}`} value={money(quote.total)} /> : null}
          {block ? <KeyValue label={m.riding.fromBlock} value={money(quote.pickupSurcharge)} /> : offered && !asking ? <KeyValue label={m.riding.lineAtStop} value={money(quote.pickupSurcharge)} /> : null}
          {quote.platformDiscount.amountMinor > 0 ? (
            <KeyValue label={m.riding.discount} value={money({ ...quote.platformDiscount, amountMinor: -quote.platformDiscount.amountMinor })} />
          ) : null}
          {quote.tax.amountMinor > 0 ? <KeyValue label={m.riding.tax} value={money(quote.tax)} /> : null}
          <Divider />
          <KeyValue strong label={m.riding.total} value={money(quote.payable)} />
        </Card>
      ) : null}

      {asking ? (
        <Hint icon="hourglass">{`${interpolate(m.join.note, { name: ride?.driver.firstName ?? m.join.theDriver })} ${m.join.once}`}</Hint>
      ) : ride && pickupAt ? (
        <Hint icon="info">
          {[
            freeUntilText(pickupAt, ride.cancellationPolicy.freeUntilMinutes, now, m, i18n),
            ride.cancellationPolicy.cashFree ? m.riding.cashNoFee : interpolate(m.riding.feeAfter, { percent: ride.cancellationPolicy.feePercent }),
            block
              ? interpolate(m.riding.blockMissed, { time: formatTime(pickupAt, i18n), stop: nameOf(ride.pickup, language), minutes: ride.waitMinutes })
              : interpolate(m.riding.beOnTime, { minutes: ride.waitMinutes }),
          ].join(' ')}
        </Hint>
      ) : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  fare: { gap: 10 },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  pay: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  cash: { width: 40, height: 40, borderRadius: 10, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.success },
});
