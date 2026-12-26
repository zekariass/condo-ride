/** Parts of a booking that several of its states show (Figma 78:301, 18:233, 18:438). */
import { useState, type ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { Booking } from '@/api/booking-types';
import { useRideSearch } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { Divider, Sheet } from '@/components/trips/parts';
import { AppText, Avatar, Button, Card, Plate } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { toParam } from '@/riding/params';
import { criteriaOf, newSearch, type RideSearch } from '@/riding/search';
import { colourOf } from '@/riding/texts';
import { colors, spacing } from '@/theme/tokens';

import { RideCard } from './parts';
import { QrCode } from './qr-code';

export function DriverCard({ booking, children }: { booking: Booking; children?: ReactNode }) {
  const { language } = useI18n();
  const { driver, vehicle } = booking.ride;
  return (
    <Card style={styles.card}>
      <View style={styles.row}>
        <Avatar name={driver.firstName} />
        <View style={styles.flex}>
          <AppText variant="bodyStrong">{driver.firstName}</AppText>
          <AppText variant="caption" color={colors.gray}>
            {`${vehicle.make} ${vehicle.model} · ${colourOf(vehicle, language)}`}
          </AppText>
        </View>
        {/* The server sends it once the booking is confirmed, not for a request. */}
        {vehicle.plate ? <Plate text={vehicle.plate} /> : null}
      </View>
      {children}
    </Card>
  );
}

/** PIN and QR large enough for the driver to read or scan. */
export function PassSheet({ boarding, onClose }: { boarding: NonNullable<Booking['boarding']>; onClose: () => void }) {
  const { m } = useI18n();
  return (
    <Sheet title={m.follow.passTitle} onClose={onClose} footer={<Button variant="secondary" label={m.trips.done} onPress={onClose} />}>
      <View style={styles.pass} accessible accessibilityLabel={`${m.riding.pin}: ${[...boarding.pin].join(' ')}`}>
        <AppText variant="caption" color={colors.gray}>
          {m.riding.pin}
        </AppText>
        <AppText variant="display" color={colors.teal} style={styles.digits}>
          {boarding.pin}
        </AppText>
      </View>
      <Divider />
      <QrCode payload={boarding.qrPayload} label={m.riding.qrLabel} />
      <AppText variant="caption" color={colors.gray} align="center">
        {m.riding.showDriver}
      </AppText>
    </Sheet>
  );
}

const SHOWN = 3;

type Place = Pick<Booking['pickup'], 'placeId' | 'nameEn' | 'nameAm'>;

/** The same trip again from now on, for the rest of today and tomorrow. */
export function sameTrip({ pickup, dropoff, seats }: { pickup: Place; dropoff: Place; seats: number }, now: Date, days = 2): RideSearch {
  const place = ({ placeId, nameEn, nameAm }: Place) => ({ id: placeId, nameEn, nameAm });
  return { ...newSearch(now), from: place(pickup), to: place(dropoff), seats, days };
}

/** What else goes the same way, for somebody who has just lost this ride. */
export function OtherRides({ booking }: { booking: Booking }) {
  const { m } = useI18n();
  const router = useRouter();
  const [now] = useState(() => new Date());
  const [search] = useState(() => sameTrip(booking, now));
  const [criteria] = useState(() => criteriaOf(search, now));
  const query = useRideSearch(criteria);
  const page = query.data?.pages[0];
  const rides = (page?.items ?? []).filter((ride) => ride.rideId !== booking.ride.id).slice(0, SHOWN);
  return (
    <>
      <AppText variant="heading" accessibilityRole="header">
        {m.join.others}
      </AppText>
      {rides.map((ride) => (
        <RideCard
          key={ride.rideId}
          ride={ride}
          now={now}
          onPress={() =>
            router.push({
              pathname: '/riding/ride/[id]',
              params: { id: ride.rideId, pickup: ride.pickup.placeId, dropoff: ride.dropoff.placeId, seats: String(booking.seats), searchId: page?.searchId ?? '' },
            })
          }
        />
      ))}
      {query.isPending ? (
        <Loading />
      ) : query.isError && !page ? (
        <Notice tone="warning" icon="wifiOff" body={m.join.othersFailed} />
      ) : rides.length === 0 ? (
        <AppText variant="body" color={colors.gray}>
          {m.join.noOthers}
        </AppText>
      ) : null}
      <Button variant="secondary" label={m.riding.seeAll} onPress={() => router.push({ pathname: '/riding/results', params: { search: toParam(search) } })} />
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  pass: { alignItems: 'center' },
  digits: { letterSpacing: 8, marginRight: -8 },
});
