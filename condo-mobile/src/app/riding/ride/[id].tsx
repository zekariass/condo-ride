import { useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { ApiError } from '@/api/client';
import { useRideDetails, type Section } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { RepeatLink } from '@/components/repeats/parts';
import { JoinRide } from '@/components/riding/join-ride';
import { CardHead, StopsLine } from '@/components/riding/parts';
import { RideDriverCard, StopsSheet, type RideViewProps } from '@/components/riding/ride-parts';
import { LoadFailed, Overline } from '@/components/trips/parts';
import { AppText, Button, Card, EmptyState, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDate, formatMoney, formatTime } from '@/lib/format';
import { isOnTheWay } from '@/riding/join';
import { MAX_SEATS } from '@/riding/search';
import { conditionText, freeUntilText, notBookableText, seatsText } from '@/riding/texts';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useInFront, useNow, usePull } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

/** As often as the server works out the arrival again. */
const JOIN_POLL_MS = 15_000;

/** P06 One ride: when, where to get on and off, its condition, the car, seats and what cancelling costs (Figma 17:2, 77:362). P12 when it has already left. */
export default function RideScreen() {
  const params = useLocalSearchParams<{ id: string; pickup?: string; dropoff?: string; seats?: string }>();
  const dev = useDevParams();
  return <Loaded key={`${params.id}${dev.link ?? ''}`} {...params} />;
}

function Loaded({ id, pickup, dropoff, seats }: { id: string; pickup?: string; dropoff?: string; seats?: string }) {
  const { m } = useI18n();
  const router = useRouter();
  const [section, setSection] = useState<Section>({
    ...(pickup && dropoff ? { pickupPlaceId: pickup, dropoffPlaceId: dropoff } : {}),
    seats: Math.min(MAX_SEATS, Math.max(1, Number(seats) || 1)),
  });
  const inFront = useInFront();
  const query = useRideDetails(id, section, (ride) => (inFront && ride && isOnTheWay(ride) ? JOIN_POLL_MS : false));
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  if (query.data && !(query.isError && query.isPlaceholderData)) {
    const Shown = isOnTheWay(query.data) ? JoinRide : Ride;
    return <Shown ride={query.data} section={section} busy={query.isPlaceholderData} stale={query.isError} onSection={setSection} refreshControl={<RefreshControl {...pull} />} />;
  }
  const code = query.error instanceof ApiError ? query.error.code : null;
  return (
    <StepScreen title={m.riding.rideTitle}>
      {code === 'NOT_FOUND' ? (
        <>
          <EmptyState icon="car" title={m.riding.unavailableTitle} body={m.riding.unavailableBody} />
          <Button variant="secondary" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
        </>
      ) : code === 'VALIDATION_FAILED' && section.pickupPlaceId ? (
        // The ride does not serve these stops in this order: show the whole ride, to choose again.
        <>
          <EmptyState icon="route" title={m.riding.stopsTitle} body={m.riding.stopsBody} />
          <Button variant="secondary" label={m.riding.chooseStops} onPress={() => setSection({ seats: section.seats })} />
        </>
      ) : code === 'FARE_NOT_AVAILABLE' ? (
        <>
          <EmptyState icon="cash" title={m.riding.noFareTitle} body={m.riding.noFareBody} />
          {section.pickupPlaceId ? <Button variant="secondary" label={m.riding.chooseStops} onPress={() => setSection({ seats: section.seats })} /> : null}
          <Button variant={section.pickupPlaceId ? 'soft' : 'secondary'} label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
        </>
      ) : query.isError ? (
        <LoadFailed title={m.riding.rideFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Ride({ ride, section, busy, stale, onSection, refreshControl }: RideViewProps) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const dev = useDevParams();
  const { searchId } = useLocalSearchParams<{ searchId?: string }>();
  const [choosing, setChoosing] = useState(dev.open === 'stops');
  const seats = section.seats ?? 1;
  const cash = ride.paymentMethods.includes('CASH');
  const refused = ride.bookable
    ? cash
      ? null
      : { title: m.riding.noCashTitle, body: m.riding.noCashBody }
    : notBookableText(ride.notBookableReason, m);
  const condition = ride.conditionalDeparture ? conditionText(ride.conditionalDeparture, m, i18n) : null;
  const policy = ride.cancellationPolicy;

  const select = (pickupPlaceId: string, dropoffPlaceId: string) => onSection({ pickupPlaceId, dropoffPlaceId, seats });
  const setSeats = (next: number) => onSection({ pickupPlaceId: ride.pickup.placeId, dropoffPlaceId: ride.dropoff.placeId, seats: next });
  const confirm = () =>
    router.push({
      pathname: '/riding/confirm',
      params: {
        rideId: ride.rideId,
        pickup: ride.pickup.placeId,
        dropoff: ride.dropoff.placeId,
        seats: String(seats),
        seen: String(ride.total.amountMinor),
        ...(searchId ? { searchId } : {}),
      },
    });

  return (
    <StepScreen
      title={m.riding.rideTitle}
      refreshControl={refreshControl}
      footer={
        <View style={styles.footer}>
          <View style={styles.flex}>
            <AppText variant="title" numberOfLines={1} adjustsFontSizeToFit>
              {formatMoney(ride.total, language)}
            </AppText>
            <AppText variant="caption" color={colors.gray}>
              {`${seatsText(seats, m)} · ${m.trips.paymentCash}`}
            </AppText>
          </View>
          <View style={styles.book}>
            <Button variant="secondary" label={seats === 1 ? m.riding.book : m.riding.bookSeats} loading={busy} disabled={refused !== null || stale} onPress={confirm} />
          </View>
        </View>
      }>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {refused && !busy ? <Notice tone="danger" title={refused.title} body={refused.body} /> : null}

      <Card style={styles.card}>
        <View style={styles.top}>
          <View style={styles.flex}>
            <AppText variant="title">{`${formatTime(ride.pickup.at, i18n)} → ${formatTime(ride.dropoff.at, i18n)}`}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {formatDate(ride.pickup.at, i18n)}
            </AppText>
          </View>
          <View style={styles.end}>
            <AppText variant="heading" color={colors.teal}>
              {formatMoney(ride.farePerSeat, language)}
            </AppText>
            <AppText variant="micro" color={colors.gray}>
              {m.trips.perSeat}
            </AppText>
          </View>
        </View>
        <View style={styles.row}>
          <StatusPill label={ride.route.code} />
          <AppText variant="captionStrong" color={colors.gray} style={styles.flex}>
            {nameOf(ride.route, language)}
          </AppText>
        </View>
      </Card>

      {condition ? <Notice tone="warning" title={condition.title} body={`${condition.body} ${m.riding.conditionNoCharge}`} /> : null}

      <Card style={styles.card}>
        <CardHead title={m.riding.yourStops} action={m.trips.change} onPress={() => setChoosing(true)} />
        <StopsLine stops={ride.stops} from={ride.pickup.seq} to={ride.dropoff.seq} />
      </Card>

      <RideDriverCard ride={ride} seats={seats} busy={busy} onSeats={setSeats} />

      {ride.repeatable ? <RepeatLink from={{ rideId: ride.rideId, pickup: ride.pickup.placeId, dropoff: ride.dropoff.placeId, seats }} /> : null}

      <Card style={styles.card}>
        <Overline>{m.riding.cancelling}</Overline>
        <AppText variant="caption">
          {[
            freeUntilText(ride.pickup.at, policy.freeUntilMinutes, now, m, i18n),
            policy.cashFree ? m.riding.cashNoFee : interpolate(m.riding.feeAfter, { percent: policy.feePercent }),
          ].join(' ')}
        </AppText>
      </Card>

      {choosing ? <StopsSheet ride={ride} onSelect={select} onClose={() => setChoosing(false)} /> : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  end: { alignItems: 'flex-end' },
  card: { gap: spacing.md },
  top: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  footer: { flexDirection: 'row', alignItems: 'center', gap: spacing.lg },
  book: { flex: 1.2 },
});
