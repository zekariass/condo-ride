/** Trips in lists: the next one on Today (Figma D02, D02a) and the rows under their day (D13). */
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { DriverRide } from '@/api/ride-types';
import { AppText, Card, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { colors, radius, spacing } from '@/theme/tokens';
import { dayText, nameOf, nextTripText, rideStatus, tileTime } from '@/trips/texts';
import { groupByDay, minutesUntil } from '@/trips/view';

import { Divider, DriverSeats, Overline } from './parts';

function useOpenTrip(): (ride: DriverRide) => void {
  const router = useRouter();
  return (ride) => router.push({ pathname: '/driving/trip/[id]', params: { id: ride.id } });
}

export function NextTripCard({ ride, now }: { ride: DriverRide; now: Date }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const open = useOpenTrip();
  const minutes = minutesUntil(ride.departureAt, now);
  const soon = ride.status === 'IN_PROGRESS' || minutes < 60;
  const booked = interpolate(m.trips.bookedFree, { booked: ride.seatsBooked, free: ride.seatsTotal - ride.seatsBooked });
  const status = nextTripText(ride, now, m, i18n);
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${status}. ${formatTime(ride.departureAt, i18n)}. ${nameOf(ride.route, language)}. ${booked}`}
      onPress={() => open(ride)}>
      <Card style={styles.next}>
        <View style={styles.spread}>
          <View style={styles.shrink}>
            <StatusPill tone={soon ? 'amber' : 'teal'} label={status} />
          </View>
          <StatusPill tone="teal" label={ride.route.code} />
        </View>
        <View style={styles.spread}>
          <View style={styles.flex}>
            <AppText variant="title">{formatTime(ride.departureAt, i18n)}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {`${nameOf(ride.route, language)} · ${interpolate(m.trips.stopCount, { count: ride.stops.length })}`}
            </AppText>
          </View>
          <View style={styles.fare}>
            <AppText variant="heading" color={colors.teal}>
              {formatMoney(ride.farePerSeatFullRoute, language)}
            </AppText>
            <AppText variant="micro" color={colors.gray}>
              {m.trips.perSeat}
            </AppText>
          </View>
        </View>
        <Divider />
        <View style={styles.spread}>
          <AppText variant="captionStrong" color={colors.gray} style={styles.flex}>
            {booked}
          </AppText>
          <DriverSeats booked={ride.seatsBooked} total={ride.seatsTotal} />
        </View>
      </Card>
    </Pressable>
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
          <AppText variant="bodyStrong">{nameOf(ride.route, language)}</AppText>
          <AppText variant="caption" color={colors.gray}>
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
  next: { borderWidth: 1.5, borderColor: colors.teal, gap: spacing.md },
  spread: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: spacing.md },
  fare: { alignItems: 'flex-end' },
  group: { gap: spacing.sm },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.md },
  tile: {
    minWidth: 58,
    alignItems: 'center',
    borderRadius: radius.sm,
    backgroundColor: colors.bg,
    paddingHorizontal: spacing.sm,
    paddingVertical: spacing.sm,
  },
});
