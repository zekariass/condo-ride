/** "Tell me when to leave" on a booking (Figma P08b): on or off, and how long the walk to the stop takes. */
import { useEffect, useEffectEvent, useState } from 'react';
import { StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { setLeaveReminder, useUserId } from '@/api/bookings';
import { useMessageSettings } from '@/api/messages';
import { PushNotice } from '@/components/messages/parts';
import { SwitchRow } from '@/components/trips/parts';
import { AppText, Card, Chip } from '@/components/ui';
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

  if (!userId || booking.status !== 'CONFIRMED') return null;
  return (
    <Card style={styles.card}>
      <SwitchRow title={m.leave.title} detail={on ? interpolate(m.leave.walk, { minutes }) : m.leave.off} value={on} disabled={busy} onChange={(value) => void change(value ? last : null)} />
      {on ? (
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
  card: { gap: spacing.md },
  choices: { flexDirection: 'row', flexWrap: 'wrap', gap: spacing.sm },
});
