/** Home: a ride like the last ones, and the peak hours of the route shown (Figma P03b). */
import { StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { PeakWindow, UsualRideOffer } from '@/api/booking-types';
import { AppText, Button, Card, Icon } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { freeText, seatsText } from '@/riding/texts';
import { colors, radius, spacing } from '@/theme/tokens';
import { dayText, nameOf, peakText } from '@/trips/texts';

/** Opens the fare to confirm: nothing is booked from here. */
export function UsualRideCard({ offer, now }: { offer: UsualRideOffer; now: Date }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const { ride, seats } = offer;
  const when = `${dayText(isoDateInAddis(ride.pickup.at), now, m, i18n)} · ${formatTime(ride.pickup.at, i18n)}`;
  const again = () =>
    router.push({
      pathname: '/riding/confirm',
      params: { rideId: ride.rideId, pickup: ride.pickup.placeId, dropoff: ride.dropoff.placeId, seats: String(seats), seen: String(ride.total.amountMinor) },
    });
  return (
    <Card outlined style={styles.card}>
      <View style={styles.spread}>
        <AppText variant="heading" style={styles.flex}>
          {when}
        </AppText>
        <AppText variant="heading" color={colors.teal}>
          {formatMoney(ride.total, language)}
        </AppText>
      </View>
      <AppText variant="body">{`${nameOf(ride.pickup, language)} → ${nameOf(ride.dropoff, language)}`}</AppText>
      <AppText variant="caption" color={colors.gray}>
        {[seatsText(seats, m), ride.driver.firstName, `${ride.vehicle.make} ${ride.vehicle.model}`, freeText(ride.seatsAvailable, m)].join(' · ')}
      </AppText>
      <Button variant="secondary" label={m.home.bookAgain} accessibilityHint={m.home.bookAgainHint} onPress={again} />
    </Card>
  );
}

export function PeakRow({ peak, now }: { peak: PeakWindow; now: Date }) {
  const i18n = useI18n();
  const { m } = i18n;
  const { peopleLooking } = peak;
  return (
    <View style={styles.peak} accessible>
      <View style={styles.bolt}>
        <Icon name="bolt" size={12} color={colors.white} />
      </View>
      <View style={styles.flex}>
        <AppText variant="captionStrong">{peakText(peak, now, m, i18n)}</AppText>
        <AppText variant="caption" color={colors.amberDark}>
          {peopleLooking ? interpolate(m.home.peopleLooking, { count: peopleLooking }) : m.home.peakAdvice}
        </AppText>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.sm, borderWidth: 1.5, borderColor: colors.teal },
  spread: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  peak: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.md, borderRadius: radius.md, backgroundColor: colors.amberLight },
  bolt: { width: 22, height: 22, borderRadius: radius.pill, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.amber },
});
