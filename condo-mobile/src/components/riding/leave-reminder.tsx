/** "Tell me when to leave" on a booking (Figma P08b): on or off, and how long the walk to the stop takes. */
import { useEffect, useEffectEvent, useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { setLeaveReminder, useUserId } from '@/api/bookings';
import { useMessageSettings } from '@/api/messages';
import { PushNotice } from '@/components/messages/parts';
import { Toggle } from '@/components/trips/parts';
import { AppText, Card, Chip, Icon } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { push } from '@/push/push';
import { DEFAULT_WALK, walkChoices } from '@/riding/walk-minutes';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

export function LeaveReminder({ booking }: { booking: Booking }) {
  const { m } = useI18n();
  const userId = useUserId();
  const settings = useMessageSettings();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const [choosing, setChoosing] = useState(false);
  const minutes = booking.walkMinutes ?? null;
  // Turning it on again starts from what it was.
  const [last, setLast] = useState(minutes ?? DEFAULT_WALK);
  const on = minutes !== null;

  const change = async (next: number | null) => {
    if (!userId || busy || next === minutes) return;
    setBusy(true);
    setFailed(false);
    setLast(next ?? minutes ?? last);
    try {
      await setLeaveReminder(userId, booking, next);
      // They have just asked to be told: the moment to let the phone ask whether we may.
      if (!on) void push.offer();
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  };

  // Development links: `press=walk` chooses 20 minutes, `press=noleave` switches it off.
  const { press } = useDevParams();
  const pressed = useEffectEvent(() => void change(press === 'walk' ? 20 : null));
  useEffect(() => {
    if (press !== 'walk' && press !== 'noleave') return;
    const timer = setTimeout(pressed, 2000);
    return () => clearTimeout(timer);
  }, [press]);

  // Collected at the block, there is no walk to be told about.
  if (!userId || booking.status !== 'CONFIRMED' || booking.blockPickup) return null;
  return (
    <Card style={styles.card}>
      <View style={styles.row}>
        <View style={styles.bell}>
          <Icon name="bell" size={18} color={colors.amberDark} />
        </View>
        <Pressable
          style={styles.flex}
          accessibilityRole={on ? 'button' : undefined}
          accessibilityHint={on ? m.leave.choose : undefined}
          accessibilityState={on ? { expanded: choosing } : undefined}
          disabled={!on}
          hitSlop={spacing.sm}
          onPress={() => setChoosing(!choosing)}>
          <AppText variant="labelStrong">{m.leave.title}</AppText>
          <AppText variant="small" color={colors.gray}>
            {on ? interpolate(m.leave.walk, { minutes }) : m.leave.off}
            {on && !choosing ? (
              <AppText variant="smallStrong" color={colors.teal}>
                {`  ${m.trips.change}`}
              </AppText>
            ) : null}
          </AppText>
        </Pressable>
        <Toggle label={m.leave.title} hint={m.leave.off} value={on} disabled={busy} onChange={(value) => void change(value ? last : null)} />
      </View>
      {on && choosing ? (
        <View style={styles.choices} accessibilityRole="radiogroup" accessibilityLabel={m.leave.choose}>
          {walkChoices(minutes).map((choice) => (
            <Chip key={choice} label={interpolate(m.leave.minutes, { minutes: choice })} selected={choice === minutes} onPress={() => void change(choice)} />
          ))}
        </View>
      ) : null}
      {failed ? (
        <AppText variant="caption" color={colors.danger} accessibilityRole="alert" accessibilityLiveRegion="polite">
          {m.leave.failed}
        </AppText>
      ) : null}
      {booking.recurringBookingId ? (
        <AppText variant="caption" color={colors.gray}>
          {m.leave.later}
        </AppText>
      ) : null}
      {on && settings.data?.reminders === false ? (
        <AppText variant="caption" color={colors.amberDark}>
          {m.leave.remindersOff}
        </AppText>
      ) : on ? (
        <PushNotice />
      ) : null}
    </Card>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md, padding: spacing.md, paddingHorizontal: spacing.lg },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  bell: { width: 36, height: 36, borderRadius: 18, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.amberLight },
  choices: { flexDirection: 'row', flexWrap: 'wrap', gap: spacing.sm },
});
