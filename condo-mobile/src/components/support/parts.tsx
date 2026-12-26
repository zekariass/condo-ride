/** Ways into Help (Figma 102:2), and what its screens share. */
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import { useBooking } from '@/api/bookings';
import { useRide } from '@/api/rides';
import { LinkCard } from '@/components/trips/parts';
import { AppText, Card, Icon, ListRow } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { formatTime, isoDateInAddis } from '@/lib/format';
import { useSession } from '@/session/session';
import type { Role } from '@/support/help';
import { colors, spacing } from '@/theme/tokens';
import { useNow } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

/** One of them, or none for a question that is about no trip. */
export type About = { booking?: string; ride?: string };

/** On Account and on the driver's profile. */
export function HelpRow() {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <Card style={styles.row}>
      <ListRow icon="help" label={m.support.title} onPress={() => router.push('/help')} />
    </Card>
  );
}

/** On a trip: Condo Ride then knows which one it is about. */
export function GetHelp(about: About) {
  const { m } = useI18n();
  const router = useRouter();
  return <LinkCard icon="help" title={m.support.getHelp} detail={m.support.getHelpHint} onPress={() => router.push({ pathname: '/help', params: about })} />;
}

/** What a trip is asked about as decides; without a trip, the side of the app one is on. */
export function useRole({ booking, ride }: About): Role {
  const { session } = useSession();
  if (booking) return 'PASSENGER';
  return ride || (session.status === 'signedIn' && session.mode === 'driver') ? 'DRIVER' : 'PASSENGER';
}

type Place = { nameEn: string; nameAm: string };

export function AboutTrip({ booking, ride }: About) {
  if (booking) return <AboutBooking id={booking} />;
  return ride ? <AboutRide id={ride} /> : null;
}

/** Both show nothing until they are known: the trip is sent along in any case. */
function AboutBooking({ id }: { id: string }) {
  const { booking } = useBooking(id);
  return booking ? <TripCard from={booking.pickup} to={booking.dropoff} at={booking.pickup.at} code={booking.code} /> : null;
}

function AboutRide({ id }: { id: string }) {
  const { data } = useRide(id);
  return data && data.stops.length > 0 ? <TripCard from={data.stops[0]} to={data.stops[data.stops.length - 1]} at={data.departureAt} code={data.route.code} /> : null;
}

function TripCard({ from, to, at, code }: { from: Place; to: Place; at: string; code: string }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const now = useNow();
  return (
    <Card style={styles.trip}>
      <AppText variant="caption" color={colors.gray}>
        {m.support.aboutTrip}
      </AppText>
      <AppText variant="bodyStrong">{`${nameOf(from, language)} → ${nameOf(to, language)}`}</AppText>
      <AppText variant="caption" color={colors.gray}>
        {`${dayText(isoDateInAddis(at), now, m, i18n)}, ${formatTime(at, i18n)} · ${code}`}
      </AppText>
    </Card>
  );
}

/** After a rating that says something serious (P11). The driver learns of neither. */
export function TellMore({ onPress }: { onPress: () => void }) {
  const { m } = useI18n();
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => pressed && styles.pressed}>
      <Card style={styles.more}>
        <Icon name="shield" size={22} color={colors.danger} />
        <View style={styles.flex}>
          <AppText variant="bodyStrong">{m.support.tellTitle}</AppText>
          <AppText variant="caption" color={colors.gray}>
            {m.support.tellBody}
          </AppText>
        </View>
        <Icon name="chevronRight" size={16} color={colors.gray} />
      </Card>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  row: { padding: 0, overflow: 'hidden' },
  trip: { gap: spacing.xxs },
  more: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  pressed: { opacity: 0.7 },
});
