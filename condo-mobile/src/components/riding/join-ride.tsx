/** P12 Asking to join a ride that has already left (Figma 20:79). The driver decides: nothing here speaks of a booking. */
import { useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import type { Money, QuoteRequest } from '@/api/booking-types';
import { useUserId } from '@/api/bookings';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { KeyValue } from '@/components/trips/parts';
import { AppText, Button, Card, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { bookingRefusal, notBookableText, seatsText, stopsAwayText } from '@/riding/texts';
import { useBookingForm } from '@/riding/use-booking-form';
import { rideSearchStore } from '@/storage/ride-search';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

import { CardHead, JoinNote, Section } from './parts';
import { RideDriverCard, StopsSheet, type RideViewProps } from './ride-parts';

export function JoinRide(props: RideViewProps) {
  const userId = useUserId();
  const dev = useDevParams();
  const { ride, section, onSection } = props;
  const [choosing, setChoosing] = useState(dev.open === 'stops');
  if (!userId) return null;
  return (
    <>
      {/* Other stops or seats have another fare: the form starts again, and the sheet stays open. */}
      <Form key={[ride.pickup.placeId, ride.dropoff.placeId, section.seats].join()} {...props} userId={userId} onChoose={() => setChoosing(true)} />
      {choosing ? (
        <StopsSheet ride={ride} onSelect={(pickupPlaceId, dropoffPlaceId) => onSection({ pickupPlaceId, dropoffPlaceId, seats: section.seats })} onClose={() => setChoosing(false)} />
      ) : null}
    </>
  );
}

function Form({ ride, section, busy, stale, onSection, refreshControl, userId, onChoose }: RideViewProps & { userId: string; onChoose: () => void }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const { searchId } = useLocalSearchParams<{ searchId?: string }>();
  const [pending] = useState(() => rideSearchStore.attempt(userId));
  const seats = section.seats ?? 1;
  const name = ride.driver.firstName;
  const request: QuoteRequest = { rideId: ride.rideId, pickupPlaceId: ride.pickup.placeId, dropoffPlaceId: ride.dropoff.placeId, seats };
  const cash = ride.paymentMethods.includes('CASH');
  const open = ride.bookable && cash;
  const form = useBookingForm({ request, seen: ride.total, pending, searchId, userId, asking: true, ready: open && !busy });
  const { quote, agreed, changed, sending, quoting, problem } = form;

  const refusal = problem ? bookingRefusal(problem.error, problem.sent, m, true) : null;
  // A request without an answer matters more than what the ride says by now: it may be the reason for that.
  const closed = open || busy || sending || problem?.sent ? null : cash || ride.notBookableReason ? notBookableText(ride.notBookableReason, m) : { title: m.riding.noCashTitle, body: m.riding.noCashBody };
  const money = (value: Money) => formatMoney(value, language);
  const enRoute = ride.enRoute;
  const others = <Button variant="soft" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />;

  const footer = closed ? (
    ride.notBookableReason === 'ALREADY_ASKED' ? (
      <Button variant="secondary" label={m.riding.seeBookings} onPress={() => router.dismissTo('/rides')} />
    ) : (
      <>
        {ride.notBookableReason === 'CASH_NOT_AVAILABLE' ? null : <Button variant="secondary" label={m.join.laterStop} onPress={onChoose} />}
        {others}
      </>
    )
  ) : refusal?.help === 'rides' ? (
    <Button variant="secondary" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
  ) : refusal?.help === 'booking' ? (
    <Button variant="secondary" label={m.riding.seeBookings} onPress={() => router.dismissTo('/rides')} />
  ) : refusal ? (
    <Button variant="secondary" label={m.common.retry} loading={quoting} onPress={quote ? form.submit : form.askQuote} />
  ) : !quote ? (
    <Button variant="secondary" label={m.join.gettingFare} loading />
  ) : (
    <>
      <Button
        variant="secondary"
        icon="hourglass"
        label={interpolate(changed ? m.join.agree : m.join.button, { amount: money(quote.payable) })}
        loading={sending || quoting}
        disabled={stale || busy}
        onPress={form.submit}
      />
      {changed ? <Button variant="soft" label={m.join.doNotAsk} disabled={sending} onPress={() => (router.canGoBack() ? router.back() : router.replace('/'))} /> : null}
    </>
  );

  return (
    <StepScreen title={m.join.title} refreshControl={refreshControl} topOn={form.news ?? closed?.title} footer={footer}>
      <StatusPill icon="live" label={m.join.live} />
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {closed ? <Notice tone="danger" title={closed.title} body={closed.body} /> : null}
      {refusal ? <Notice tone={refusal.tone} icon={refusal.icon} title={refusal.title} body={refusal.body} /> : null}
      {changed && agreed && quote && !refusal ? (
        <Notice tone="warning" title={m.riding.fareChangedTitle} body={interpolate(m.join.fareChangedBody, { before: money(agreed), now: money(quote.payable) })} />
      ) : null}

      <Card style={styles.card}>
        <View style={styles.top}>
          <View style={styles.flex}>
            {enRoute ? (
              <>
                <AppText variant="title">{interpolate(m.join.arrives, { time: formatTime(enRoute.estimatedPickupAt, i18n) })}</AppText>
                <AppText variant="captionStrong" color={colors.teal}>
                  {`${interpolate(m.join.inMinutes, { minutes: enRoute.waitingTimeMinutes })} · ${stopsAwayText(enRoute.stopsAway, m)}`}
                </AppText>
              </>
            ) : (
              <AppText variant="title">{`${ride.route.code} · ${m.join.onTheWay}`}</AppText>
            )}
          </View>
          <View style={styles.end}>
            <AppText variant="heading" color={colors.teal}>
              {money(ride.farePerSeat)}
            </AppText>
            <AppText variant="micro" color={colors.gray}>
              {m.trips.perSeat}
            </AppText>
          </View>
        </View>
      </Card>

      <Card style={styles.card}>
        <CardHead title={m.riding.yourStops} action={m.trips.change} onPress={onChoose} />
        <Section from={ride.pickup} to={ride.dropoff} times={!!enRoute} />
      </Card>

      {closed ? null : <JoinNote name={name} />}

      <RideDriverCard ride={ride} seats={seats} busy={busy} onSeats={(next) => onSection({ pickupPlaceId: ride.pickup.placeId, dropoffPlaceId: ride.dropoff.placeId, seats: next })} />

      {quote && !closed ? (
        <Card style={styles.card}>
          <KeyValue strong label={`${m.join.payIf} · ${seatsText(seats, m)}`} value={money(quote.payable)} />
          <AppText variant="caption" color={colors.gray}>
            {interpolate(m.join.payLater, { amount: money(quote.payable) })}
          </AppText>
        </Card>
      ) : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  end: { alignItems: 'flex-end' },
  card: { gap: spacing.md },
  top: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
});
