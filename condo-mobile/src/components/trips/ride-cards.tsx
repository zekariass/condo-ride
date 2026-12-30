/** Trips in lists: the next one on Today (Figma D02, D02a) and the rows under their day (D13). */
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { DriverRide } from '@/api/ride-types';
import { useOnline } from '@/api/rides';
import { useKeep } from '@/components/running/keep';
import { AppText, Avatar, Button, Card, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { useBookedNet } from '@/running/estimate';
import { useRiders } from '@/running/hooks';
import { allowLocation, runQueue } from '@/running/runs';
import { riderName } from '@/running/texts';
import { colors, spacing } from '@/theme/tokens';
import { dayText, nameOf, nextTripText, rideStatus, tileTime } from '@/trips/texts';
import { groupByDay, isTimeToRun, minutesUntil } from '@/trips/view';

import { Divider, DriverSeats, Overline } from './parts';

function useOpenTrip(): (ride: DriverRide) => void {
  const router = useRouter();
  return (ride) => router.push({ pathname: '/driving/trip/[id]', params: { id: ride.id } });
}

/** Shown with their initials; more of them only in number. */
const FACES = 3;

export function NextTripCard({ ride, now }: { ride: DriverRide; now: Date }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const open = useOpenTrip();
  const keep = useKeep();
  const run = useRiders(ride.id);
  const riders = run?.passengers.filter((p) => p.status !== 'NO_SHOW') ?? [];
  const net = useBookedNet(ride, run?.passengers);
  const soon = isTimeToRun(ride, now);
  // Also when only this phone knows so far.
  const started = (run?.status ?? ride.status) !== 'PUBLISHED';
  const online = useOnline();
  const free = ride.seatsTotal - ride.seatsBooked;
  const places = free === 0 ? null : interpolate(ride.enRouteBookingEnabled && online ? m.trips.onTheWay : '{seats}', { seats: free === 1 ? m.trips.seatOpen : interpolate(m.trips.seatsOpen, { count: free }) });
  const booked = [
    riders.length === 0 && ride.seatsBooked === 0 ? m.trips.noRiders : riders.length === 1 ? m.trips.rider : riders.length > 1 ? interpolate(m.trips.riders, { count: riders.length }) : interpolate(m.trips.bookedOf, { booked: ride.seatsBooked, total: ride.seatsTotal }),
    places,
  ]
    .filter(Boolean)
    .join(' · ');
  const status = nextTripText(ride, now, m, i18n);
  const toRun = () => router.push({ pathname: '/driving/run/[id]', params: { id: ride.id } });
  const start = () =>
    keep(() => {
      // Without the riders on the phone the trip has to be read first; it is started from there.
      if (run && !started) {
        runQueue.command(ride.id, 'READY');
        void allowLocation(ride.id);
      }
      toRun();
    });
  return (
    <Card style={styles.next}>
      <Pressable accessibilityRole="button" accessibilityLabel={`${status}. ${formatTime(ride.departureAt, i18n)}. ${nameOf(ride.route, language)}. ${booked}`} onPress={() => open(ride)} style={styles.nextTop}>
        <View style={styles.spread}>
          <View style={styles.shrink}>
            <StatusPill dot tone={ride.status === 'IN_PROGRESS' || minutesUntil(ride.departureAt, now) < 10 ? 'amber' : 'teal'} label={status} />
          </View>
          <StatusPill tone="teal" label={ride.route.code} />
        </View>
        <View style={styles.spread}>
          <View style={styles.flex}>
            <AppText variant="clock">{formatTime(ride.departureAt, i18n)}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {`${nameOf(ride.route, language)} · ${interpolate(m.trips.stopCount, { count: ride.stops.length })}`}
            </AppText>
          </View>
          <View style={styles.fare}>
            <AppText variant="field" color={colors.teal} style={styles.bold}>
              {net && net.amountMinor > 0 ? `~${formatMoney(net, language)}` : formatMoney(ride.farePerSeatFullRoute, language)}
            </AppText>
            <AppText variant="small" color={colors.gray}>
              {net && net.amountMinor > 0 ? m.run.estimated : m.trips.perSeat}
            </AppText>
          </View>
        </View>
        <Divider />
        <View style={styles.spread}>
          {riders.length > 0 ? (
            <View style={styles.faces}>
              {riders.slice(0, FACES).map((rider, i) => (
                <View key={rider.bookingId} style={[styles.face, i > 0 && styles.faceOver]}>
                  <Avatar name={riderName(rider, m)} size={28} />
                </View>
              ))}
            </View>
          ) : null}
          <AppText variant="small" color={colors.gray} style={styles.flex}>
            {booked}
          </AppText>
          <DriverSeats booked={ride.seatsBooked} total={ride.seatsTotal} />
        </View>
      </Pressable>
      <View style={styles.buttons}>
        {started ? null : (
          <View style={styles.flex}>
            <Button variant="white" icon="list" label={m.run.manifestShort} onPress={toRun} />
          </View>
        )}
        {started ? (
          <View style={styles.flex}>
            <Button variant="secondary" icon="route" label={m.run.openTrip} onPress={toRun} />
          </View>
        ) : soon ? (
          <View style={styles.flex}>
            <Button variant="secondary" icon="route" label={m.run.startTrip} onPress={start} />
          </View>
        ) : null}
      </View>
    </Card>
  );
}

function TripRow({ ride, showStatus }: { ride: DriverRide; showStatus: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const open = useOpenTrip();
  const { time, period } = tileTime(ride.departureAt, i18n);
  const status = rideStatus(ride.status, m);
  const detail = `${ride.route.code} · ${interpolate(m.trips.bookedOf, { booked: ride.seatsBooked, total: ride.seatsTotal })}`;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${formatTime(ride.departureAt, i18n)}. ${nameOf(ride.route, language)}. ${detail}${showStatus ? `. ${status.label}` : ''}`}
      onPress={() => open(ride)}>
      <Card style={styles.row}>
        <View style={styles.tile}>
          <AppText variant="bodyStrong">{time}</AppText>
          {period ? (
            <AppText variant="micro" color={colors.gray}>
              {period}
            </AppText>
          ) : null}
        </View>
        <View style={styles.flex}>
          <AppText variant="labelStrong">{nameOf(ride.route, language)}</AppText>
          <AppText variant="small" color={colors.gray}>
            {detail}
          </AppText>
        </View>
        {showStatus ? <StatusPill tone={status.tone} label={status.label} /> : <DriverSeats booked={ride.seatsBooked} total={ride.seatsTotal} />}
      </Card>
    </Pressable>
  );
}

export function TripsByDay({ rides, now }: { rides: DriverRide[]; now: Date }) {
  const i18n = useI18n();
  return groupByDay(rides).map(({ day, rides: trips }) => (
    <View key={day} style={styles.group}>
      <Overline>{dayText(day, now, i18n.m, i18n)}</Overline>
      {trips.map((ride) => (
        <TripRow key={ride.id} ride={ride} showStatus={ride.status !== 'PUBLISHED'} />
      ))}
    </View>
  ));
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shrink: { flexShrink: 1 },
  bold: { fontWeight: '700' },
  next: { borderWidth: 1.5, borderColor: colors.teal, gap: spacing.md },
  nextTop: { gap: spacing.md },
  faces: { flexDirection: 'row' },
  face: { padding: 1.5, borderRadius: 16, backgroundColor: colors.white },
  faceOver: { marginLeft: -11 },
  buttons: { flexDirection: 'row', gap: 10 },
  spread: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: spacing.md },
  fare: { alignItems: 'flex-end' },
  group: { gap: spacing.sm },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.md },
  tile: {
    minWidth: 58,
    alignItems: 'center',
    borderRadius: 10,
    backgroundColor: colors.bg,
    paddingHorizontal: spacing.sm,
    paddingVertical: spacing.sm,
  },
});
