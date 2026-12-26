/** On a ride: share it, call for help, and see that a call for help is on (Figma 18:438, P17). */
import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { Booking } from '@/api/booking-types';
import { AppText, Card, Icon, ListRow, type IconName } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime } from '@/lib/format';
import { useSos } from '@/safety/keeper';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

import { ShareSheet } from './share-sheet';

const openEmergency = (router: ReturnType<typeof useRouter>, rideId: string) => router.push({ pathname: '/safety/emergency', params: { ride: rideId } });

/** For the passenger: from the booking until they have got off. */
export function SafetyTiles({ booking }: { booking: Booking }) {
  const { m } = useI18n();
  const router = useRouter();
  const [sharing, setSharing] = useState(useDevParams().open === 'share');
  return (
    <>
      <View style={styles.tiles}>
        <Tile icon="share" label={m.safety.shareTile} onPress={() => setSharing(true)} />
        <Tile danger icon="alert" label={m.safety.emergency} onPress={() => openEmergency(router, booking.ride.id)} />
      </View>
      {sharing ? <ShareSheet bookingId={booking.id} onClose={() => setSharing(false)} /> : null}
    </>
  );
}

export function EmergencyTile({ rideId }: { rideId: string }) {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <View style={styles.tiles}>
      <Tile danger icon="alert" label={m.safety.emergency} onPress={() => openEmergency(router, rideId)} />
    </View>
  );
}

function Tile({ icon, label, danger, onPress }: { icon: IconName; label: string; danger?: boolean; onPress: () => void }) {
  const color = danger ? colors.danger : colors.dark;
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={label} onPress={onPress} style={({ pressed }) => [styles.tile, danger && styles.tileDanger, pressed && styles.pressed]}>
      <Icon name={icon} size={20} color={color} />
      <AppText variant="captionStrong" color={color} align="center">
        {label}
      </AppText>
    </Pressable>
  );
}

/** While a call for help is on: at the top of every screen of the ride. */
export function SosBanner({ rideId }: { rideId: string }) {
  const i18n = useI18n();
  const { m } = i18n;
  const router = useRouter();
  const { phase, sos } = useSos(rideId);
  if (phase === 'none' || phase === 'refused' || sos?.safeAt) return null;
  const title = sos ? interpolate(m.safety.sentAt, { time: formatTime(sos.raisedAt, i18n) }) : phase === 'trying' ? m.safety.notSentTitle : m.safety.sending;
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={`${title}. ${m.safety.openCall}`} onPress={() => openEmergency(router, rideId)} style={({ pressed }) => [styles.banner, pressed && styles.pressed]}>
      <Icon name="alert" size={22} color={colors.white} />
      <View style={styles.flex}>
        <AppText variant="bodyStrong" color={colors.white}>
          {title}
        </AppText>
        <AppText variant="caption" color={colors.white}>
          {m.safety.openCall}
        </AppText>
      </View>
      <Icon name="chevronRight" size={16} color={colors.white} />
    </Pressable>
  );
}

/** On Account and on the driver's profile. */
export function TrustedContactsRow() {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <Card style={styles.row}>
      <ListRow icon="people" label={m.safety.contacts} onPress={() => router.push('/safety/contacts')} />
    </Card>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  tiles: { flexDirection: 'row', gap: spacing.md },
  tile: { flex: 1, minHeight: touchTarget + 16, alignItems: 'center', justifyContent: 'center', gap: spacing.xs, padding: spacing.sm, borderRadius: radius.md, backgroundColor: colors.white },
  tileDanger: { backgroundColor: colors.dangerLight },
  pressed: { opacity: 0.7 },
  banner: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.lg, borderRadius: radius.md, backgroundColor: colors.danger },
  row: { padding: 0, overflow: 'hidden' },
});
