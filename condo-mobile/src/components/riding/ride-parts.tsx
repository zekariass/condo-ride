/** Shared by the screen of a ride that is booked (P06) and of one that is joined on its way (P12). */
import { StyleSheet, View } from 'react-native';

import type { RideDetails } from '@/api/booking-types';
import type { Section } from '@/api/bookings';
import { Divider, OptionRow, Overline, RoundButton, Sheet } from '@/components/trips/parts';
import { AppText, Avatar, Button, Icon, Plate, SeatIndicator, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime } from '@/lib/format';
import { isOnTheWay } from '@/riding/join';
import { MAX_SEATS } from '@/riding/search';
import { colourOf, freeText } from '@/riding/texts';
import { colors, radius, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

import { SeatsLine } from './parts';
import { Stars } from './sheet-parts';

export interface RideViewProps {
  ride: RideDetails;
  section: Section;
  /** The numbers shown are still those of the choice before. */
  busy: boolean;
  stale: boolean;
  onSection: (section: Section) => void;
}

/** Who drives what (Figma 17:2). */
export function RideDriverCard({ ride }: { ride: RideDetails }) {
  const { m, language } = useI18n();
  const { driver, vehicle } = ride;
  return (
    <View style={styles.card}>
      <View style={styles.row}>
        <Avatar name={driver.firstName} photoId={driver.photoId} size={52} />
        <View style={styles.text}>
          <View style={styles.name}>
            <AppText variant="name" style={styles.shrink}>
              {driver.firstName}
            </AppText>
            {driver.verified ? <StatusPill icon="shield" label={m.riding.verified} /> : null}
          </View>
          <Stars rating={driver.rating} count={driver.ratingCount} />
        </View>
      </View>
      <Divider />
      <View style={styles.row}>
        <View style={styles.car}>
          <Icon name={vehicle.categoryCode === 'CAR' ? 'car' : 'bus'} size={24} />
        </View>
        <View style={styles.text}>
          <AppText variant="labelStrong">{`${vehicle.make} ${vehicle.model} · ${colourOf(vehicle, language)}`}</AppText>
          <Plate text={vehicle.plateMasked} />
        </View>
        <SeatIndicator total={ride.seatsTotal} free={ride.seatsAvailable} label={interpolate(m.home.seatsLeft, { free: ride.seatsAvailable, total: ride.seatsTotal })} />
      </View>
    </View>
  );
}

/** For themselves and people with them. */
export function SeatsRow({ ride, seats, onSeats }: { ride: RideDetails; seats: number; onSeats: (seats: number) => void }) {
  const { m } = useI18n();
  return (
    <View style={styles.row}>
      <View style={styles.flex}>
        <AppText variant="subhead">{m.riding.seats}</AppText>
        <AppText variant="small" color={colors.gray}>
          {interpolate(m.riding.onYourSection, { free: freeText(ride.seatsAvailable, m) })}
        </AppText>
      </View>
      <RoundButton icon="minus" label={m.trips.fewer} disabled={seats <= 1} onPress={() => onSeats(seats - 1)} />
      <SeatsLine seats={seats} />
      <RoundButton icon="plus" label={m.trips.moreSeats} disabled={seats >= Math.min(ride.seatsAvailable, MAX_SEATS)} onPress={() => onSeats(seats + 1)} />
    </View>
  );
}

export function StopsSheet({ ride, onSelect, onClose }: { ride: RideDetails; onSelect: (pickup: string, dropoff: string) => void; onClose: () => void }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const { stops, pickup, dropoff } = ride;
  // Of a ride on its way these are not when it comes.
  const when = (at: string) => (isOnTheWay(ride) ? interpolate(m.join.planned, { time: formatTime(at, i18n) }) : formatTime(at, i18n));
  const after = (seq: number) => stops.filter((stop) => stop.dropoff && stop.seq > seq);
  const getOn = stops.filter((stop) => stop.pickup && after(stop.seq).length > 0);
  // Getting on later than where they get off moves the drop-off to the next stop that has one.
  const pickUpAt = (seq: number, placeId: string) => onSelect(placeId, dropoff.seq > seq ? dropoff.placeId : after(seq)[0].placeId);
  return (
    <Sheet title={m.riding.yourStops} onClose={onClose} footer={<Button variant="secondary" label={m.trips.done} onPress={onClose} />}>
      <Overline>{m.riding.getOn}</Overline>
      {getOn.map((stop) => (
        <OptionRow key={stop.seq} title={nameOf(stop, language)} detail={when(stop.plannedDepartureAt)} selected={stop.seq === pickup.seq} onPress={() => pickUpAt(stop.seq, stop.placeId)} />
      ))}
      <Overline>{m.riding.getOff}</Overline>
      {after(pickup.seq).map((stop) => (
        <OptionRow key={stop.seq} title={nameOf(stop, language)} detail={when(stop.plannedArrivalAt)} selected={stop.seq === dropoff.seq} onPress={() => onSelect(pickup.placeId, stop.placeId)} />
      ))}
    </Sheet>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shrink: { flexShrink: 1 },
  card: { gap: spacing.md, padding: 14, borderRadius: radius.lg, backgroundColor: colors.bg },
  text: { flex: 1, gap: 5, alignItems: 'flex-start' },
  name: { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: spacing.sm },
  car: { width: 52, height: 40, borderRadius: 10, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.white },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
});
