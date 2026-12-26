/** Pieces of the route alerts (Figma P05d, P14a, P14b). */
import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { SavedRoute } from '@/api/alert-types';
import { switchAlert } from '@/api/alerts';
import { alertText, nextRidesText } from '@/alerts/texts';
import { Toggle } from '@/components/trips/parts';
import { AppText, Card, Icon, StatusPill } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

/** Under the rides found: to be told about others. */
export function AlertOffer({ onPress }: { onPress: () => void }) {
  const { m } = useI18n();
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={`${m.alerts.offered} ${m.alerts.offeredBody} ${m.alerts.offer}`} onPress={onPress} style={({ pressed }) => [styles.offer, pressed && styles.pressed]}>
      <View style={styles.flex}>
        <AppText variant="captionStrong" color={colors.tealDark}>
          {m.alerts.offered}
        </AppText>
        <AppText variant="caption" color={colors.tealDark}>
          {m.alerts.offeredBody}
        </AppText>
      </View>
      <AppText variant="captionStrong" color={colors.teal}>
        {m.alerts.offer}
      </AppText>
    </Pressable>
  );
}

export function NewAlertButton({ onPress }: { onPress: () => void }) {
  const { m } = useI18n();
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={m.alerts.create} hitSlop={8} onPress={onPress} style={({ pressed }) => [styles.create, pressed && styles.pressed]}>
      <Icon name="plus" size={14} color={colors.onTeal} />
      <AppText variant="captionStrong" color={colors.onTeal}>
        {m.alerts.create}
      </AppText>
    </Pressable>
  );
}

/** The card opens the alert to change it; the switch and the rides found work by themselves. */
export function AlertCard({ alert, now }: { alert: SavedRoute; now: Date }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const on = alert.alertsEnabled;
  const way = `${nameOf(alert.origin, language)} → ${nameOf(alert.destination, language)}`;
  const when = alertText(alert, m, i18n);
  const next = on ? alert.nextRides : null;

  const change = async (value: boolean) => {
    setBusy(true);
    setFailed(false);
    try {
      await switchAlert(alert, value);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card style={styles.card}>
      <View style={styles.row}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel={`${way}. ${when}`}
          accessibilityHint={m.alerts.edit}
          onPress={() => router.push({ pathname: '/riding/alert', params: { id: alert.id } })}
          style={styles.open}>
          <View style={[styles.tile, !on && styles.tileOff]}>
            <Icon name="route" size={20} color={on ? colors.teal : colors.gray} />
          </View>
          <View style={styles.flex}>
            <AppText variant="bodyStrong" color={on ? colors.dark : colors.gray}>
              {way}
            </AppText>
            <AppText variant="caption" color={colors.gray}>
              {when}
            </AppText>
          </View>
        </Pressable>
        <Toggle label={way} value={on} disabled={busy} onChange={(value) => void change(value)} />
      </View>
      {next && next.count > 0 ? (
        <Pressable
          accessibilityRole="button"
          accessibilityHint={m.alerts.seeRides}
          hitSlop={12}
          onPress={() => router.push({ pathname: '/riding/alert-rides', params: { id: alert.id, day: next.day } })}
          style={styles.next}>
          <StatusPill tone="success" label={nextRidesText(next, now, m, i18n)} />
          <Icon name="chevronRight" size={12} color={colors.success} />
        </Pressable>
      ) : next ? (
        <StatusPill tone="gray" label={nextRidesText(next, now, m, i18n)} />
      ) : null}
      {failed ? (
        <AppText variant="caption" color={colors.danger} accessibilityRole="alert">
          {m.alerts.changeFailed}
        </AppText>
      ) : null}
    </Card>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  pressed: { opacity: 0.85 },
  offer: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.lg, borderRadius: radius.lg, backgroundColor: colors.tealBg },
  create: { flexDirection: 'row', alignItems: 'center', gap: spacing.xs + spacing.xxs, minHeight: 34, paddingHorizontal: spacing.lg, borderRadius: radius.pill, backgroundColor: colors.teal },
  card: { padding: spacing.md + spacing.xxs, gap: spacing.sm },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  open: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget },
  tile: { width: 40, height: 40, borderRadius: radius.md, backgroundColor: colors.tealBg, alignItems: 'center', justifyContent: 'center' },
  tileOff: { backgroundColor: colors.bg },
  next: { flexDirection: 'row', alignItems: 'center', gap: spacing.xs, alignSelf: 'flex-start' },
});
