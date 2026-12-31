/** A ride to take (Figma P03, P05): when, for how much, from where to where, with whom and how many seats are left. */
import { Pressable, StyleSheet, View } from 'react-native';

import type { TimelineRide } from '@/api/booking-types';
import { Divider } from '@/components/trips/parts';
import { AppText, Avatar, Icon, RouteLine, SeatIndicator } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { departureNote } from '@/riding/home-route';
import type { Pill } from '@/riding/pills';
import { colourOf } from '@/riding/texts';
import { colors, radius, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

/** In a row that is swiped sideways. */
export const RIDE_CARD = { width: 300, gap: spacing.md };

/** What a ride of the timeline and one that was searched for have in common. */
export type CardRide = Pick<TimelineRide, 'pickup' | 'dropoff' | 'vehicle' | 'driver' | 'seatsTotal' | 'seatsAvailable' | 'farePerSeat' | 'departureCommitment' | 'enRoute'>;

const NOTE = {
  teal: { back: colors.tealBg, text: colors.teal },
  success: { back: colors.successLight, text: colors.success },
  amber: { back: colors.amberLight, text: colors.amberDark },
  gray: { back: colors.bg, text: colors.gray },
} as const;

/** `rail`: one of a row. `marked`: the one the map shows. `walk` and `condition`: a line each, if there is something to say. */
export function RideCard({ ride, now, rail, marked, pill, walk, condition, onPress }: {
  ride: CardRide;
  now: Date;
  rail?: boolean;
  marked?: boolean;
  pill?: Pill;
  walk?: string;
  condition?: string;
  onPress: () => void;
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const { driver, vehicle, pickup, dropoff } = ride;
  // A condition with a line of its own is not said twice.
  const note = departureNote(condition ? { ...ride, departureCommitment: 'GUARANTEED' } : ride, now, m, i18n);
  const time = formatTime(pickup.at, i18n);
  const price = formatMoney(ride.farePerSeat, language);
  const seats = ride.seatsAvailable > 0 ? interpolate(m.home.seatsLeft, { free: ride.seatsAvailable, total: ride.seatsTotal }) : m.home.partOfWay;
  const car = `${vehicle.make} ${vehicle.model} · ${colourOf(vehicle, language)}`;
  const minutes = Math.max(1, Math.round((Date.parse(dropoff.at) - Date.parse(pickup.at)) / 60_000));
  const said = [time, note.label, pill?.label, `${nameOf(pickup, language)} – ${nameOf(dropoff, language)}`, `${price} ${m.trips.perSeat}`, condition, walk, `${driver.firstName}, ${car}`, seats];
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={said.filter(Boolean).join('. ')}
      onPress={onPress}
      style={({ pressed }) => [styles.card, rail && styles.rail, marked && styles.marked, pressed && styles.pressed]}>
      <View style={styles.top}>
        <View style={styles.when}>
          <AppText variant="figure" numberOfLines={1}>
            {time}
          </AppText>
          <View style={styles.notes}>
            <View style={[styles.note, { backgroundColor: NOTE[note.tone].back }]}>
              <Icon name={note.icon} size={12} color={NOTE[note.tone].text} />
              <AppText variant="microStrong" color={NOTE[note.tone].text} numberOfLines={1} style={styles.shrink}>
                {note.label}
              </AppText>
            </View>
            {pill ? (
              <View style={[styles.note, { backgroundColor: NOTE[pill.tone].back }]}>
                <AppText variant="microStrong" color={NOTE[pill.tone].text} numberOfLines={1} style={styles.shrink}>
                  {pill.label}
                </AppText>
              </View>
            ) : null}
          </View>
        </View>
        <View style={styles.price}>
          <AppText variant="figure" color={colors.teal}>
            {price}
          </AppText>
          <AppText variant="micro" color={colors.gray} style={styles.regular}>
            {m.trips.perSeat}
          </AppText>
        </View>
      </View>
      <RouteLine from={nameOf(pickup, language)} to={nameOf(dropoff, language)} duration={interpolate(m.home.minutes, { minutes })} />
      {condition ? (
        <View style={[styles.line, styles.warn]}>
          <Icon name="people" size={14} color={colors.amberDark} />
          <AppText variant="smallStrong" color={colors.amberDark} style={styles.shrink}>
            {condition}
          </AppText>
        </View>
      ) : null}
      {walk ? (
        <View style={styles.line}>
          <Icon name="walk" size={14} color={colors.gray} />
          <AppText variant="small" color={colors.gray} style={[styles.shrink, styles.medium]}>
            {walk}
          </AppText>
        </View>
      ) : null}
      <Divider />
      <View style={styles.driver}>
        <Avatar name={driver.firstName} photoId={driver.photoId} />
        <View style={styles.about}>
          <View style={styles.name}>
            <AppText variant="labelStrong" numberOfLines={1} style={styles.shrink}>
              {driver.firstName}
            </AppText>
            {driver.rating == null ? null : (
              <>
                <Icon name="starFull" size={12} color={colors.amber} />
                <AppText variant="smallStrong">{driver.rating.toFixed(1)}</AppText>
              </>
            )}
          </View>
          <AppText variant="small" color={colors.gray} numberOfLines={1}>
            {car}
          </AppText>
        </View>
        <SeatIndicator total={ride.seatsTotal} free={ride.seatsAvailable} label={seats} />
      </View>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  shrink: { flexShrink: 1 },
  regular: { fontWeight: '400' },
  medium: { fontWeight: '500' },
  pressed: { opacity: 0.8 },
  card: { gap: spacing.md, padding: spacing.lg, borderRadius: radius.lg, borderWidth: 1, borderColor: colors.line, backgroundColor: colors.white },
  rail: { width: RIDE_CARD.width },
  marked: { borderWidth: 1.5, borderColor: colors.teal },
  top: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
  when: { flex: 1, gap: spacing.xs, alignItems: 'flex-start' },
  notes: { flexDirection: 'row', flexWrap: 'wrap', gap: spacing.xs },
  note: { maxWidth: '100%', flexDirection: 'row', alignItems: 'center', gap: spacing.xs, paddingHorizontal: 6, paddingVertical: 3, borderRadius: 6 },
  price: { alignItems: 'flex-end', gap: spacing.xxs },
  line: { flexDirection: 'row', alignItems: 'center', gap: 6, paddingHorizontal: spacing.sm, paddingVertical: 6, borderRadius: radius.sm, backgroundColor: colors.bg },
  warn: { backgroundColor: colors.amberLight },
  driver: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  about: { flex: 1, gap: 3 },
  name: { flexDirection: 'row', alignItems: 'center', gap: spacing.xs },
});
