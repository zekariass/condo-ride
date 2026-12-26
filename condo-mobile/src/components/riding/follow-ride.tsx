/** P09 The vehicle on its way to the passenger (Figma 18:233) and P10 on board (18:438). */
import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { useLiveRide, useUserId } from '@/api/bookings';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { useDirections } from '@/components/running/parts';
import { EmergencyTile, SafetyTiles, SosBanner } from '@/components/safety/parts';
import { AppText, Button, Card, StatusPill } from '@/components/ui';
import { interpolate, useI18n, type I18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { followRide, OLD_AFTER_MS, type Follow } from '@/riding/follow';
import { stopsAwayText } from '@/riding/texts';
import { useTick } from '@/running/hooks';
import { clockText, secondsLeft } from '@/running/timing';
import { colors, radius, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useInFront } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

import { DriverCard, OtherRides, PassSheet } from './booking-parts';
import { CancelSheet } from './cancel-sheet';
import { VehicleLine } from './vehicle-line';

type RefreshControl = React.ComponentProps<typeof StepScreen>['refreshControl'];

export function FollowRide({ booking, stale, refreshControl }: { booking: Booking; stale: boolean; refreshControl: RefreshControl }) {
  const i18n = useI18n();
  const { m } = i18n;
  const inFront = useInFront();
  const live = useLiveRide(booking.ride.id, inFront);
  const now = useTick();
  const view = followRide(booking, live.data, now);
  // One missed answer is nothing to worry about; a minute without any is.
  const offlineSince = live.data && now - Date.parse(live.data.serverTime) > OLD_AFTER_MS && live.isError ? live.data.serverTime : null;
  const notice = offlineSince ? (
    <Notice tone="warning" icon="wifiOff" body={interpolate(m.follow.offline, { time: formatTime(offlineSince, i18n) })} />
  ) : (live.isError && !live.data) || stale ? (
    <Notice tone="warning" icon="wifiOff" body={booking.boarding ? m.riding.offlineSaved : m.common.offline} />
  ) : null;

  if (view.phase === 'ending') {
    return (
      <StepScreen title={m.follow.title} refreshControl={refreshControl}>
        <SosBanner rideId={booking.ride.id} />
        <Notice title={m.follow.endingTitle} body={m.follow.endingBody} />
        <DriverCard booking={booking} />
        <EmergencyTile rideId={booking.ride.id} />
      </StepScreen>
    );
  }
  return (
    <StepScreen title={m.follow.title} refreshControl={refreshControl}>
      <SosBanner rideId={booking.ride.id} />
      {notice}
      {view.phase === 'aboard' ? <Aboard booking={booking} view={view} /> : <Coming booking={booking} view={view} now={now} />}
    </StepScreen>
  );
}

function Coming({ booking, view, now }: { booking: Booking; view: Follow; now: number }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const userId = useUserId();
  const dev = useDevParams();
  const [showing, setShowing] = useState(dev.open === 'pass');
  const [cancelling, setCancelling] = useState(dev.open === 'cancel');
  const walk = useDirections('foot');
  const name = booking.ride.driver.firstName;
  const { boarding, pickup } = booking;
  const { phase } = view;
  const joined = booking.participationType === 'EN_ROUTE';
  const beThere = joined ? view.at : pickup.at;
  const heading = headline(view, booking, name, now, i18n);
  const instructions = (language === 'am' && pickup.instructionsAm) || pickup.instructionsEn;
  const cancel = booking.cancellable && userId ? <Button variant="dangerOutline" label={m.riding.cancel} onPress={() => setCancelling(true)} /> : null;
  return (
    <>
      {joined && phase === 'coming' ? <Notice tone="success" title={interpolate(m.join.acceptedTitle, { name })} body={m.join.acceptedBody} /> : null}

      <Card style={phase === 'waiting' ? styles.here : styles.card}>
        <View style={styles.top}>
          <View style={styles.flex} accessible accessibilityLiveRegion="polite">
            <AppText variant="title">{heading.title}</AppText>
            <AppText variant="body" color={colors.gray}>
              {interpolate(m.follow.at, { stop: nameOf(pickup, language) })}
            </AppText>
          </View>
          {boarding ? (
            <Pressable accessibilityRole="button" accessibilityLabel={`${m.riding.pin}: ${[...boarding.pin].join(' ')}. ${m.follow.pinShow}`} onPress={() => setShowing(true)} style={({ pressed }) => [styles.pin, pressed && styles.pressed]}>
              <AppText variant="micro" color={colors.tealDark}>
                {`${m.riding.pin} · QR`}
              </AppText>
              <AppText variant="title" color={colors.teal} style={styles.digits}>
                {boarding.pin}
              </AppText>
            </Pressable>
          ) : null}
        </View>
        {heading.body ? (
          <AppText variant="body" color={heading.urgent ? colors.amberDark : colors.dark}>
            {heading.body}
          </AppText>
        ) : null}
        {phase === 'coming' && view.stopsAway !== null ? <StatusPill icon="live" label={stopsAwayText(view.stopsAway, m)} /> : null}
        {instructions && phase !== 'left' ? (
          <AppText variant="caption" color={colors.gray}>
            {instructions}
          </AppText>
        ) : null}
        {boarding && phase === 'waiting' ? <Button variant="secondary" icon="qr" label={m.follow.pinShow} onPress={() => setShowing(true)} /> : null}
      </Card>

      {view.lateMinutes > 0 && !view.overdue && phase === 'coming' ? (
        <Notice tone="warning" icon="clock" title={interpolate(m.follow.lateTitle, { minutes: view.lateMinutes })} body={[m.follow.lateBody, booking.cancellable ? m.follow.lateCancel : null].filter(Boolean).join(' ')} />
      ) : null}

      {phase === 'ahead' || phase === 'coming' ? (
        <>
          <View style={styles.tiles}>
            {/* Too late for that when the vehicle runs late: the notices above say what to do. */}
            {Date.parse(beThere) > now ? <Tile tone="amber" label={m.follow.beThere} value={formatTime(beThere, i18n)} help={joined ? m.follow.beThereJoin : m.follow.beThereHelp} /> : null}
            <Tile label={m.follow.waits} value={interpolate(m.follow.waitsMinutes, { minutes: view.graceMinutes })} help={m.follow.waitsHelp} />
          </View>
          <Button variant="soft" icon="walk" label={m.follow.directions} onPress={() => walk(pickup)} />
        </>
      ) : null}

      {view.stops.length > 0 ? (
        <>
          <AppText variant="heading" accessibilityRole="header">
            {view.vehicle ? m.follow.progress : m.riding.yourStops}
          </AppText>
          <VehicleLine view={view} booking={booking} />
        </>
      ) : null}

      <DriverCard booking={booking} />
      <SafetyTiles booking={booking} />
      {phase === 'left' ? <OtherRides booking={booking} /> : cancel}

      {showing && boarding ? <PassSheet boarding={boarding} onClose={() => setShowing(false)} /> : null}
      {cancelling && booking.cancellable && userId ? <CancelSheet booking={booking} userId={userId} onClose={() => setCancelling(false)} /> : null}
    </>
  );
}

/** What is happening and what to do about it. */
function headline(view: Follow, booking: Booking, name: string, now: number, i18n: I18n): { title: string; body?: string; urgent?: boolean } {
  const { m } = i18n;
  const time = formatTime(view.at, i18n);
  switch (view.phase) {
    case 'waiting': {
      const seconds = view.waitsUntil ? secondsLeft(view.waitsUntil, now) : null;
      const until =
        seconds === null
          ? null
          : seconds > 0
            ? interpolate(m.follow.waitingUntil, { name, time: formatTime(view.waitsUntil as string, i18n), left: clockText(seconds) })
            : interpolate(m.follow.waitingOver, { name });
      return { title: m.follow.waitingTitle, body: [until, m.follow.waitingDo].filter(Boolean).join('\n'), urgent: true };
    }
    case 'left':
      return { title: m.follow.leftTitle, body: interpolate(m.follow.leftBody, { name }), urgent: true };
    case 'ahead':
      return view.overdue
        ? { title: m.follow.overdueTitle, body: interpolate(m.follow.overdueStart, { time: formatTime(booking.pickup.at, i18n) }), urgent: true }
        : { title: interpolate(m.follow.aheadTitle, { time: formatTime(booking.pickup.at, i18n) }), body: interpolate(m.follow.aheadBody, { name }) };
    default:
      if (view.overdue) return { title: m.follow.overdueTitle, body: interpolate(m.follow.overdueBody, { time }), urgent: true };
      return {
        title:
          view.minutes < 1
            ? view.approximate ? m.follow.comingAboutNow : m.follow.comingNow
            : interpolate(view.approximate ? m.follow.comingAbout : m.follow.comingTitle, { minutes: view.minutes }),
        body: view.approximate ? interpolate(m.follow.about, { time }) : time,
      };
  }
}

function Tile({ label, value, help, tone }: { label: string; value: string; help: string; tone?: 'amber' }) {
  const amber = tone === 'amber';
  return (
    <View style={[styles.tile, amber && styles.tileAmber]} accessible>
      <AppText variant="caption" color={amber ? colors.amberDark : colors.gray}>
        {label}
      </AppText>
      <AppText variant="heading" color={amber ? colors.amberDark : colors.dark}>
        {value}
      </AppText>
      <AppText variant="micro" color={amber ? colors.amberDark : colors.gray}>
        {help}
      </AppText>
    </View>
  );
}

function Aboard({ booking, view }: { booking: Booking; view: Follow }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const amount = formatMoney(booking.fare.payable, language);
  const stop = nameOf(booking.dropoff, language);
  const current = view.stops.find((one) => one.arrivedAt && !one.departedAt && !one.passed);
  const time = formatTime(view.at, i18n);
  const arrive = view.overdue || view.minutes < 1 ? m.follow.aboardDue : interpolate(view.approximate ? m.follow.aboardArriveAbout : m.follow.aboardArrive, { time, minutes: view.minutes });
  const there = current?.seq === booking.dropoff.seq;
  const { next } = view;
  const nextTime = next?.eta ? (view.approximate || next.approximate ? interpolate(m.follow.about, { time: formatTime(next.eta, i18n) }) : formatTime(next.eta, i18n)) : null;
  return (
    <>
      <View style={styles.banner} accessible accessibilityLiveRegion="polite">
        <AppText variant="title" color={colors.onTeal}>
          {there ? m.follow.aboardStop : interpolate(m.follow.aboardTitle, { stop })}
        </AppText>
        {there ? null : (
          <AppText variant="bodyStrong" color={colors.onTeal}>
            {arrive}
          </AppText>
        )}
        {current ? (
          <AppText variant="body" color={colors.onTealMuted}>
            {interpolate(m.follow.aboardAt, { stop: nameOf(current, language) })}
          </AppText>
        ) : next && nextTime && next.seq !== booking.dropoff.seq ? (
          <AppText variant="body" color={colors.onTealMuted}>
            {interpolate(m.follow.aboardNext, { stop: nameOf(next, language), time: nextTime })}
          </AppText>
        ) : null}
      </View>
      {booking.paymentMethod === 'CASH' && booking.cashCollectionStatus === 'PENDING' ? (
        <Notice tone="warning" icon="cash" body={interpolate(m.follow.payDriver, { amount, name: booking.ride.driver.firstName })} />
      ) : booking.cashCollectionStatus === 'COLLECTED' ? (
        <Notice tone="success" icon="cash" body={interpolate(m.follow.paid, { amount })} />
      ) : null}
      {view.stops.length > 0 ? <VehicleLine view={view} booking={booking} /> : null}
      <DriverCard booking={booking}>
        {booking.boardedAt ? (
          <AppText variant="caption" color={colors.gray}>
            {interpolate(m.follow.boardedAt, { time: formatTime(booking.boardedAt, i18n) })}
          </AppText>
        ) : null}
      </DriverCard>
      <SafetyTiles booking={booking} />
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  here: { gap: spacing.md, borderWidth: 2, borderColor: colors.amber },
  top: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
  pin: { alignItems: 'center', backgroundColor: colors.tealBg, borderRadius: radius.md, paddingHorizontal: spacing.md, paddingVertical: spacing.sm },
  pressed: { opacity: 0.7 },
  digits: { letterSpacing: 3, marginRight: -3 },
  tiles: { flexDirection: 'row', gap: spacing.md },
  tile: { flex: 1, gap: spacing.xxs, padding: spacing.md, borderRadius: radius.md, backgroundColor: colors.white },
  tileAmber: { backgroundColor: colors.amberLight },
  banner: { gap: spacing.xs, padding: spacing.lg, borderRadius: radius.lg, backgroundColor: colors.teal },
});
