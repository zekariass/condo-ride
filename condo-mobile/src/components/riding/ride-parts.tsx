/** Shared by the screen of a ride that is booked (P06) and of one that is joined on its way (P12). */
import type { ComponentProps } from 'react';
import { StyleSheet, View } from 'react-native';

import type { RideDetails } from '@/api/booking-types';
import type { Section } from '@/api/bookings';
import type { StepScreen } from '@/components/driver/step-screen';
import { Divider, KeyValue, OptionRow, Overline, RoundButton, Sheet } from '@/components/trips/parts';
import { AppText, Avatar, Button, Card, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { isOnTheWay } from '@/riding/join';
import { MAX_SEATS } from '@/riding/search';
import { colourOf, freeText } from '@/riding/texts';
import { colors, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

import { Score, SeatsLine } from './parts';

export interface RideViewProps {
  ride: RideDetails;
  section: Section;
  /** The numbers shown are still those of the choice before. */
  busy: boolean;
  stale: boolean;
  onSection: (section: Section) => void;
  refreshControl: ComponentProps<typeof StepScreen>['refreshControl'];
}

/** Who drives what, and how many seats. */
export function RideDriverCard({ ride, seats, busy, onSeats }: { ride: RideDetails; seats: number; busy: boolean; onSeats: (seats: number) => void }) {
  const { m, language } = useI18n();
  return (
    <Card style={styles.card}>
      <View style={styles.row}>
        <Avatar name={ride.driver.firstName} />
        <View style={styles.flex}>
          <AppText variant="bodyStrong">{ride.driver.firstName}</AppText>
        <Score rating={ride.driver.rating} />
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
        <RoundButton icon="minus" label={m.trips.fewer} disabled={seats <= 1} onPress={() => onSeats(seats - 1)} />
        <SeatsLine seats={seats} />
        <RoundButton icon="plus" label={m.trips.moreSeats} disabled={seats >= Math.min(ride.seatsAvailable, MAX_SEATS)} onPress={() => onSeats(seats + 1)} />
      </View>
      {seats > 1 ? <KeyValue strong label={`${seats} × ${formatMoney(ride.farePerSeat, language)}`} value={busy ? '…' : formatMoney(ride.total, language)} /> : null}
    </Card>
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
  card: { gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
});
