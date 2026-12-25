import { useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { ApiError } from '@/api/client';
import type { RideDetails } from '@/api/booking-types';
import { useRideDetails, type Section } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { CardHead, SeatsLine, StopsLine } from '@/components/riding/parts';
import { Divider, KeyValue, LoadFailed, OptionRow, Overline, RoundButton, Sheet } from '@/components/trips/parts';
import { AppText, Avatar, Button, Card, EmptyState, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDate, formatMoney, formatTime } from '@/lib/format';
import { MAX_SEATS } from '@/riding/search';
import { colourOf, conditionText, freeText, freeUntilText, notBookableText, seatsText } from '@/riding/texts';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

/** P06 One ride: when, where to get on and off, its condition, the car, seats and what cancelling costs (Figma 17:2, 77:362). */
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
  const query = useRideDetails(id, section);
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  if (query.data && !(query.isError && query.isPlaceholderData)) {
    return <Ride ride={query.data} section={section} busy={query.isPlaceholderData} stale={query.isError} onSection={setSection} refreshControl={<RefreshControl {...pull} />} />;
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

function Ride({ ride, section, busy, stale, onSection, refreshControl }: {
  ride: RideDetails;
  section: Section;
  /** The numbers shown are still those of the choice before. */
  busy: boolean;
  stale: boolean;
  onSection: (section: Section) => void;
  refreshControl: React.ComponentProps<typeof StepScreen>['refreshControl'];
}) {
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

      <Card style={styles.card}>
        <View style={styles.row}>
          <Avatar name={ride.driver.firstName} />
          <View style={styles.flex}>
            <AppText variant="bodyStrong">{ride.driver.firstName}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {`${ride.vehicle.make} ${ride.vehicle.model} · ${colourOf(ride.vehicle, language)}`}
            </AppText>
            <AppText variant="caption" color={colors.gray}>
              {ride.vehicle.plateMasked}
            </AppText>
          </View>
          {ride.driver.verified ? <StatusPill icon="shield" label={m.riding.verified} /> : null}
        </View>
        <Divider />
        <View style={styles.row}>
          <View style={styles.flex}>
            <AppText variant="bodyStrong">{m.riding.seats}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {interpolate(m.riding.onYourSection, { free: freeText(ride.seatsAvailable, m) })}
            </AppText>
          </View>
          <RoundButton icon="minus" label={m.trips.fewer} disabled={seats <= 1} onPress={() => setSeats(seats - 1)} />
          <SeatsLine seats={seats} />
          <RoundButton icon="plus" label={m.trips.moreSeats} disabled={seats >= Math.min(ride.seatsAvailable, MAX_SEATS)} onPress={() => setSeats(seats + 1)} />
        </View>
        {seats > 1 ? <KeyValue strong label={`${seats} × ${formatMoney(ride.farePerSeat, language)}`} value={busy ? '…' : formatMoney(ride.total, language)} /> : null}
      </Card>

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

function StopsSheet({ ride, onSelect, onClose }: { ride: RideDetails; onSelect: (pickup: string, dropoff: string) => void; onClose: () => void }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const { stops, pickup, dropoff } = ride;
  const after = (seq: number) => stops.filter((stop) => stop.dropoff && stop.seq > seq);
  const getOn = stops.filter((stop) => stop.pickup && after(stop.seq).length > 0);
  // Getting on later than where they get off moves the drop-off to the next stop that has one.
  const pickUpAt = (seq: number, placeId: string) => onSelect(placeId, dropoff.seq > seq ? dropoff.placeId : after(seq)[0].placeId);
  return (
    <Sheet title={m.riding.yourStops} onClose={onClose} footer={<Button variant="secondary" label={m.trips.done} onPress={onClose} />}>
      <Overline>{m.riding.getOn}</Overline>
      {getOn.map((stop) => (
        <OptionRow key={stop.seq} title={nameOf(stop, language)} detail={formatTime(stop.plannedDepartureAt, i18n)} selected={stop.seq === pickup.seq} onPress={() => pickUpAt(stop.seq, stop.placeId)} />
      ))}
      <Overline>{m.riding.getOff}</Overline>
      {after(pickup.seq).map((stop) => (
        <OptionRow key={stop.seq} title={nameOf(stop, language)} detail={formatTime(stop.plannedArrivalAt, i18n)} selected={stop.seq === dropoff.seq} onPress={() => onSelect(pickup.placeId, stop.placeId)} />
      ))}
    </Sheet>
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
