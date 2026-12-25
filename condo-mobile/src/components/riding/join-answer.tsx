/** P12a Waiting for the driver's answer (Figma 46:7) and P12b no seat after all (46:203). */
import { useState } from 'react';
import { StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { useUserId } from '@/api/bookings';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { KeyValue } from '@/components/trips/parts';
import { AppText, Button, Card, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import type { JoinState } from '@/riding/join';
import { seatsText, stopsAwayText } from '@/riding/texts';
import { useTick } from '@/running/hooks';
import { clockText, secondsLeft } from '@/running/timing';
import { colors, radius, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

import { DriverCard, OtherRides } from './booking-parts';
import { CancelSheet } from './cancel-sheet';
import { Section } from './parts';

type RefreshControl = React.ComponentProps<typeof StepScreen>['refreshControl'];

export function JoinWaiting({ booking, stale, refreshControl }: { booking: Booking; stale: boolean; refreshControl: RefreshControl }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const userId = useUserId();
  const dev = useDevParams();
  const now = useTick();
  const [withdrawing, setWithdrawing] = useState(dev.open === 'cancel');
  const name = booking.ride.driver.firstName;
  const left = booking.driverResponseExpiresAt ? secondsLeft(booking.driverResponseExpiresAt, now) : null;
  const over = left === 0;
  const { enRoute } = booking;
  return (
    <StepScreen
      title={interpolate(m.join.waitingTitle, { name })}
      refreshControl={refreshControl}
      footer={booking.cancellable && userId ? <Button variant="soft" label={m.join.withdraw} disabled={over} onPress={() => setWithdrawing(true)} /> : undefined}>
      <StatusPill tone="amber" icon="hourglass" label={m.join.sent} />
      <AppText variant="body">{interpolate(m.join.waitingBody, { name })}</AppText>
      {stale ? <Notice tone="warning" icon="wifiOff" body={interpolate(m.join.offline, { name })} /> : null}

      <View style={styles.wait} accessible accessibilityRole="timer">
        <Icon name="hourglass" size={24} color={colors.amberDark} />
        <View style={styles.flex}>
          <AppText variant="heading" color={colors.amberDark}>
            {over ? m.join.timeUp : left === null ? m.join.sent : interpolate(m.join.timeLeft, { time: clockText(left) })}
          </AppText>
          <AppText variant="caption" color={colors.amberDark}>
            {over ? m.join.timeUpBody : interpolate(m.join.held, { name })}
          </AppText>
        </View>
      </View>

      <Card style={styles.card}>
        <AppText variant="captionStrong" color={colors.gray}>
          {m.join.boardAt}
        </AppText>
        <Section from={{ ...booking.pickup, at: enRoute?.estimatedPickupAt ?? booking.pickup.at }} to={booking.dropoff} />
        {enRoute ? (
          <AppText variant="captionStrong" color={colors.teal}>
            {`${interpolate(m.join.arrives, { time: formatTime(enRoute.estimatedPickupAt, i18n) })} · ${stopsAwayText(enRoute.stopsAway, m)}`}
          </AppText>
        ) : null}
        <KeyValue strong label={`${m.join.payIf} · ${seatsText(booking.seats, m)}`} value={formatMoney(booking.fare.payable, language)} />
      </Card>

      <DriverCard booking={booking} />
      <AppText variant="caption" color={colors.gray} align="center">
        {m.join.canClose}
      </AppText>
      {withdrawing && booking.cancellable && userId ? <CancelSheet booking={booking} userId={userId} onClose={() => setWithdrawing(false)} /> : null}
    </StepScreen>
  );
}

export function JoinEnded({ booking, state, refreshControl }: { booking: Booking; state: Exclude<JoinState, 'waiting' | null>; refreshControl: RefreshControl }) {
  const { m } = useI18n();
  const name = booking.ride.driver.firstName;
  const title = { rejected: interpolate(m.join.rejectedTitle, { name }), expired: m.join.expiredTitle, withdrawn: m.join.withdrawnTitle }[state];
  return (
    <StepScreen title={title} refreshControl={refreshControl}>
      <AppText variant="body">{`${m.join.notBooked} ${m.join.once}`}</AppText>
      <OtherRides booking={booking} />
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  wait: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.lg, borderRadius: radius.lg, backgroundColor: colors.amberLight },
});
