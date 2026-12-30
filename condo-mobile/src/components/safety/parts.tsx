/** On a ride: share it, call for help, and see that a call for help is on (Figma 18:438, P17). */
import { useState, type ReactNode } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { Booking } from '@/api/booking-types';
import { MapButton } from '@/components/riding/home-parts';
import { ActionTile, Tiles } from '@/components/riding/sheet-parts';
import { AppText, Card, Icon, ListRow } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime } from '@/lib/format';
import { useSos } from '@/safety/keeper';
import { colors, radius, shadow, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

import { ShareSheet } from './share-sheet';

const openEmergency = (router: ReturnType<typeof useRouter>, rideId: string) => router.push({ pathname: '/safety/emergency', params: { ride: rideId } });

/** On the map of a ride (Figma 18:233). */
export function SafetyButton({ rideId }: { rideId: string }) {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={m.safety.safety} onPress={() => openEmergency(router, rideId)} style={({ pressed }) => [styles.button, pressed && styles.pressed]}>
      <Icon name="shield" size={18} color={colors.danger} />
      <AppText variant="labelStrong" color={colors.danger}>
        {m.safety.safety}
      </AppText>
    </Pressable>
  );
}

/** The same for the driver, who has no room for the word (Figma 24:132). */
export function EmergencyButton({ rideId }: { rideId: string }) {
  const { m } = useI18n();
  const router = useRouter();
  return <MapButton icon="alert" label={m.safety.emergency} tone={colors.danger} onPress={() => openEmergency(router, rideId)} />;
}

/** For the passenger: from the booking until they have got off. `children`: what else can be done, between or instead of calling for help. */
export function SafetyTiles({ booking, children }: { booking: Booking; children?: ReactNode }) {
  const { m } = useI18n();
  const router = useRouter();
  const [sharing, setSharing] = useState(useDevParams().open === 'share');
  return (
    <>
      <Tiles>
        <ActionTile icon="share" label={m.safety.shareTile} onPress={() => setSharing(true)} />
        {children ?? <ActionTile danger icon="alert" label={m.safety.emergency} onPress={() => openEmergency(router, booking.ride.id)} />}
      </Tiles>
      {sharing ? <ShareSheet bookingId={booking.id} onClose={() => setSharing(false)} /> : null}
    </>
  );
}

export function EmergencyTile({ rideId }: { rideId: string }) {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <Tiles>
      <ActionTile danger icon="alert" label={m.safety.emergency} onPress={() => openEmergency(router, rideId)} />
    </Tiles>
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
  button: { height: 44, flexDirection: 'row', alignItems: 'center', gap: 6, paddingHorizontal: spacing.lg, borderRadius: 22, backgroundColor: colors.white, ...shadow.float },
  pressed: { opacity: 0.7 },
  banner: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.lg, borderRadius: radius.md, backgroundColor: colors.danger },
  row: { padding: 0, overflow: 'hidden' },
});
