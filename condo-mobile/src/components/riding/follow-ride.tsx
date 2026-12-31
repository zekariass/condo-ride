/** P09 The vehicle on its way to the passenger (Figma 18:233) and P10 on board (18:438): the map, and what to do now. */
import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { useLiveRide, useUserId } from '@/api/bookings';
import type { RideLive } from '@/api/run-types';
import { useRoutes } from '@/api/rides';
import { ReachDriver } from '@/components/contact/parts';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { MapBanner, MapScreen, pictureOf } from '@/components/map/map-screen';
import { useDirections } from '@/components/running/parts';
import { EmergencyTile, SafetyButton, SafetyTiles, SosBanner } from '@/components/safety/parts';
import { Divider } from '@/components/trips/parts';
import { AppText, Button, Icon, type IconName } from '@/components/ui';
import { interpolate, useI18n, type I18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { inTown, type Spot } from '@/map/geo';
import { useMyPlace } from '@/map/my-place';
import { tripPicture, walkTo } from '@/map/trip';
import { pickupName } from '@/riding/block';
import { approach, followRide, isBehind, OLD_AFTER_MS, shownStops, type Follow } from '@/riding/follow';
import { useTick } from '@/running/hooks';
import { clockText, secondsLeft } from '@/running/timing';
import { colors, radius, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useInFront } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

import { CancelSheet } from './cancel-sheet';
import { OtherRides } from './other-rides';
import { PassSheet } from './pass-sheet';
import { ActionTile, DriverRow, SheetHead } from './sheet-parts';
import { StopTrack } from './stop-track';

type RefreshControl = React.ComponentProps<typeof StepScreen>['refreshControl'];

/** Where the sheet begins, as a part of the screen (Figma: 449 and 440 of 844). */
const COMING_TOP = 0.532;
const ABOARD_TOP = 0.521;

export function FollowRide({ booking, stale, refreshControl }: { booking: Booking; stale: boolean; refreshControl: RefreshControl }) {
  const i18n = useI18n();
  const { m } = i18n;
  const inFront = useInFront();
  const live = useLiveRide(booking.ride.id, inFront);
  const { me } = useMyPlace();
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
        <DriverRow driver={booking.ride.driver} vehicle={booking.ride.vehicle} aside={<ReachDriver bookingId={booking.id} name={booking.ride.driver.firstName} />} />
        <EmergencyTile rideId={booking.ride.id} />
      </StepScreen>
    );
  }
  const Shown = view.phase === 'aboard' ? Aboard : Coming;
  return (
    <Shown
      booking={booking}
      view={view}
      live={live.data}
      now={now}
      me={me && inTown(me) ? me : null}
      notices={
        <>
          <SosBanner rideId={booking.ride.id} />
          {notice}
        </>
      }
    />
  );
}

interface Props {
  booking: Booking;
  view: Follow;
  live?: RideLive;
  now: number;
  me: Spot | null;
  notices: React.ReactNode;
}

/** Of the vehicle on its road; without an answer yet, the way as it was booked. */
function useTrip({ booking, view, live, me }: Pick<Props, 'booking' | 'view' | 'live' | 'me'>) {
  const routes = useRoutes();
  const route = routes.data?.find((one) => one.id === booking.ride.route.id);
  const { pickup, blockPickup, dropoff } = booking;
  const stops = live?.stops.length
    ? live.stops.map((stop) => ({ id: stop.placeId, seq: stop.seq, ...stop.location, behind: isBehind(stop) }))
    : (route?.locations ?? []).map((stop) => ({ id: stop.placeId, seq: stop.seq, ...stop.place.location }));
  const aboard = view.phase === 'aboard' || view.phase === 'left';
  return tripPicture({
    line: route?.geometry?.coordinates,
    stops: stops.filter((stop) => stop.seq <= dropoff.seq),
    from: pickup.location,
    to: dropoff.location,
    vehicle: live?.position,
    me,
    // Once it stands at the stop, that is where to go.
    homes: blockPickup && view.phase !== 'waiting' ? [{ id: 'block', label: blockPickup.label, ...blockPickup.location }] : [],
    see: aboard ? 'rest' : live?.position ? 'meet' : 'all',
  });
}

function Coming({ booking, view, live, now, me, notices }: Props) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const userId = useUserId();
  const dev = useDevParams();
  const [showing, setShowing] = useState(dev.open === 'pass');
  const [cancelling, setCancelling] = useState(dev.open === 'cancel');
  const walkThere = useDirections('foot');
  const trip = useTrip({ booking, view, live, me });
  const { boarding, blockPickup: block, pickup, ride } = booking;
  const stop = nameOf(pickup, language);
  const name = ride.driver.firstName;
  const { phase } = view;
  const joined = booking.participationType === 'EN_ROUTE';
  const beThere = joined ? view.at : pickup.at;
  const heading = headline(view, booking, name, now, i18n);
  const instructions = (language === 'am' && pickup.instructionsAm) || pickup.instructionsEn;
  const before = phase === 'ahead' || phase === 'coming';
  const time = (at: string | number) => formatTime(new Date(at), i18n);

  const tag = view.positionOld
    ? interpolate(m.follow.seen, { time: time(view.positionAt as string) })
    : phase === 'coming' && !view.overdue
      ? interpolate(m.home.minutes, { minutes: `${view.approximate ? '~' : ''}${view.minutes}` })
      : undefined;
  const picture = pictureOf(trip, {
    from: { name: block ? stop : interpolate(m.follow.yourStop, { stop }), mark: 'own' },
    to: { name: nameOf(booking.dropoff, language) },
    car: { label: [view.positionOld ? m.follow.vehicleOld : m.follow.vehicle, tag].filter(Boolean).join('. '), tag },
  });

  const walk = walkTo(me, pickup.location) ?? booking.walkMinutes ?? null;
  const leaveIn = walk === null ? null : Math.floor((Date.parse(beThere) - now) / 60_000) - walk;
  const done = approach(view, live?.startedAt, now);
  // It counts from the planned time at the earliest.
  const waitsUntil = Math.max(Date.parse(view.at), Date.parse(pickup.at)) + view.earlierMs + view.graceMinutes * 60_000;
  return (
    <>
      <MapScreen
        picture={picture}
        sheetTop={COMING_TOP}
        right={<SafetyButton rideId={ride.id} />}
        footer={boarding && phase === 'waiting' ? <Button variant="secondary" icon="qr" label={m.follow.pinShow} onPress={() => setShowing(true)} /> : undefined}>
        <SheetHead
          title={heading.title}
          below={heading.below}
          aside={
            boarding ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel={`${m.riding.pin}: ${[...boarding.pin].join(' ')}. ${m.follow.pinShow}`}
                onPress={() => setShowing(true)}
                style={({ pressed }) => [styles.pin, pressed && styles.pressed]}>
                <AppText variant="microStrong" color={colors.teal} style={styles.pinLabel}>
                  {m.riding.pin}
                </AppText>
                <AppText variant="field" color={colors.teal} style={styles.digits}>
                  {boarding.pin}
                </AppText>
              </Pressable>
            ) : null
          }
        />
        {done === null ? null : (
          <View style={styles.progress} accessibilityElementsHidden importantForAccessibility="no-hide-descendants">
            <View style={[styles.done, { width: `${done * 100}%` }]} />
          </View>
        )}
        {notices}
        {joined && phase === 'coming' ? <Notice tone="success" title={interpolate(m.join.acceptedTitle, { name })} body={m.join.acceptedBody} /> : null}
        {heading.body ? <Notice tone="warning" icon="clock" body={heading.body} /> : null}
        {view.lateMinutes > 0 && !view.overdue && phase === 'coming' ? (
          <Notice tone="warning" icon="clock" title={interpolate(m.follow.lateTitle, { minutes: view.lateMinutes })} body={[block ? m.follow.blockLate : m.follow.lateBody, booking.cancellable ? m.follow.lateCancel : null].filter(Boolean).join(' ')} />
        ) : null}

        {before ? (
          <View style={styles.tiles}>
            {/* Too late for that when the vehicle runs late: the notices above say what to do. */}
            {Date.parse(beThere) <= now ? null : block ? (
              <Fact amber icon="home" title={interpolate(m.riding.beOutside, { time: time(beThere) })} detail={m.follow.beThereHelp} />
            ) : leaveIn === null ? (
              <Fact amber icon="walk" title={interpolate(m.riding.beAtStop, { time: time(beThere) })} detail={joined ? m.follow.beThereJoin : m.follow.beThereHelp} />
            ) : (
              <Fact amber icon="walk" title={leaveIn > 0 ? interpolate(m.follow.leaveIn, { minutes: leaveIn }) : m.follow.leaveNow} detail={interpolate(m.follow.walkToStop, { minutes: walk as number })} />
            )}
            {/* Without the time of the stop there is nothing to say about waiting there. */}
            {block && !view.earlierMs ? null : (
              <Fact
                icon="clock"
                title={interpolate(m.follow.waitsUntil, { time: time(waitsUntil) })}
                detail={block ? interpolate(m.follow.blockGrace, { stop }) : interpolate(m.follow.graceAt, { minutes: view.graceMinutes })}
              />
            )}
          </View>
        ) : null}
        {phase === 'coming' && (view.positionOld || !view.positionAt) ? (
          <AppText variant="small" color={view.positionOld ? colors.amberDark : colors.gray}>
            {view.positionOld ? interpolate(m.follow.seenOld, { time: time(view.positionAt as string), minutes: view.positionAgeMinutes }) : m.follow.noPosition}
          </AppText>
        ) : null}
        {instructions && phase !== 'left' && (!block || phase === 'waiting') ? (
          <AppText variant="small" color={colors.gray}>
            {`${stop}: ${instructions}`}
          </AppText>
        ) : null}

        <Divider />
        <DriverRow driver={ride.driver} vehicle={ride.vehicle} aside={<ReachDriver bookingId={booking.id} name={name} />} />
        <SafetyTiles booking={booking}>
          {(block ? phase === 'waiting' : before) ? <ActionTile icon="walk" label={m.follow.walkTile} onPress={() => walkThere(pickup)} /> : null}
          {booking.cancellable && userId && phase !== 'left' ? <ActionTile danger icon="close" label={m.follow.cancelTile} onPress={() => setCancelling(true)} /> : null}
        </SafetyTiles>
        {phase === 'left' ? <OtherRides booking={booking} /> : null}
      </MapScreen>
      {showing && boarding ? <PassSheet boarding={boarding} onClose={() => setShowing(false)} /> : null}
      {cancelling && booking.cancellable && userId ? <CancelSheet booking={booking} userId={userId} onClose={() => setCancelling(false)} /> : null}
    </>
  );
}

/** What is happening and what to do about it. */
function headline(view: Follow, booking: Booking, name: string, now: number, i18n: I18n): { title: string; below?: string; body?: string } {
  const { m, language } = i18n;
  const block = !!booking.blockPickup;
  const stop = nameOf(booking.pickup, language);
  // Where it comes to, until it has reached or left the stop.
  const place = view.phase === 'waiting' || view.phase === 'left' ? stop : pickupName(booking, language);
  const time = formatTime(view.at, i18n);
  const at = interpolate(m.follow.at, { stop: place });
  const below = at.charAt(0).toUpperCase() + at.slice(1);
  switch (view.phase) {
    case 'waiting': {
      const seconds = view.waitsUntil ? secondsLeft(view.waitsUntil, now) : null;
      const until =
        seconds === null
          ? null
          : seconds > 0
            ? interpolate(m.follow.waitingUntil, { name, time: formatTime(view.waitsUntil as string, i18n), left: clockText(seconds) })
            : interpolate(m.follow.waitingOver, { name });
      return { title: m.follow.waitingTitle, below, body: [until, block ? interpolate(m.follow.blockWaiting, { stop }) : m.follow.waitingDo].filter(Boolean).join('\n') };
    }
    case 'left':
      return { title: m.follow.leftTitle, below, body: interpolate(m.follow.leftBody, { name }) };
    case 'ahead':
      return view.overdue
        ? { title: m.follow.overdueTitle, below, body: interpolate(block ? m.follow.blockStart : m.follow.overdueStart, { time: formatTime(booking.pickup.at, i18n) }) }
        : { title: interpolate(m.follow.aheadTitle, { time: formatTime(booking.pickup.at, i18n) }), below: `${below}. ${interpolate(m.follow.aheadBody, { name })}` };
    default:
      if (view.overdue) return { title: m.follow.overdueTitle, below, body: interpolate(block ? m.follow.blockOverdue : m.follow.overdueBody, { time, stop }) };
      return {
        title:
          view.minutes < 1
            ? view.approximate ? m.follow.comingAboutNow : m.follow.comingNow
            : interpolate(view.approximate ? m.follow.comingAbout : m.follow.comingTitle, { minutes: view.minutes }),
        below: view.approximate ? `${below} · ${interpolate(m.follow.about, { time })}` : view.lateMinutes === 0 && booking.participationType === 'ADVANCE' ? interpolate(m.follow.atOnTime, { stop: place, time }) : `${below} · ${time}`,
      };
  }
}

function Fact({ icon, title, detail, amber }: { icon: IconName; title: string; detail: string; amber?: boolean }) {
  return (
    <View style={[styles.fact, amber && styles.factAmber]} accessible>
      <Icon name={icon} size={20} color={amber ? colors.amberDark : colors.dark} />
      <View style={styles.flex}>
        <AppText variant="captionStrong" color={amber ? colors.amberDark : colors.dark}>
          {title}
        </AppText>
        <AppText variant="micro" color={colors.gray} style={styles.regular}>
          {detail}
        </AppText>
      </View>
    </View>
  );
}

function Aboard({ booking, view, live, me, notices }: Props) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const trip = useTrip({ booking, view, live, me });
  const { ride, dropoff } = booking;
  const amount = formatMoney(booking.fare.payable, language);
  const stop = nameOf(dropoff, language);
  const current = view.stops.find((one) => one.arrivedAt && !isBehind(one));
  const time = formatTime(view.at, i18n);
  const due = view.overdue || view.minutes < 1;
  const there = current?.seq === dropoff.seq;
  const { next } = view;
  const nextMinutes = next?.eta && live ? Math.max(1, Math.round((Date.parse(next.eta) - Date.parse(live.serverTime)) / 60_000)) : null;
  const detail = current
    ? interpolate(m.follow.aboardAt, { stop: nameOf(current, language) })
    : next && nextMinutes && next.seq !== dropoff.seq
      ? interpolate(m.follow.aboardNext, { stop: nameOf(next, language), time: interpolate(m.home.minutes, { minutes: `${view.approximate || next.approximate ? '~' : ''}${nextMinutes}` }) })
      : due
        ? m.follow.aboardDue
        : undefined;
  const nextSeq = current?.seq ?? next?.seq;
  const picture = pictureOf(trip, { to: { name: `${stop} · ${time}` }, car: { label: view.positionOld ? m.follow.vehicleOld : m.follow.vehicle, tag: view.positionOld ? interpolate(m.follow.seen, { time: formatTime(view.positionAt as string, i18n) }) : undefined } });
  return (
    <MapScreen
      picture={picture}
      sheetTop={ABOARD_TOP}
      banner={
        <MapBanner
          title={there ? m.follow.aboardStop : interpolate(m.follow.aboardTitle, { stop })}
          detail={there ? undefined : detail}
          figure={there || due ? undefined : interpolate(m.home.minutes, { minutes: `${view.approximate ? '~' : ''}${view.minutes}` })}
          caption={interpolate(view.approximate ? m.follow.arriveAbout : m.follow.arriveAt, { time })}
        />
      }>
      {notices}
      {booking.paymentMethod === 'CASH' && booking.cashCollectionStatus === 'PENDING' ? (
        <Notice tone="warning" icon="cash" body={interpolate(m.follow.payDriver, { amount, name: ride.driver.firstName })} />
      ) : booking.cashCollectionStatus === 'COLLECTED' ? (
        <Notice tone="success" icon="cash" body={interpolate(m.follow.paid, { amount })} />
      ) : null}
      {view.stops.length > 1 ? (
        <>
          <View style={styles.part}>
            <AppText variant="subhead" accessibilityRole="header">
              {m.follow.tripProgress}
            </AppText>
            <StopTrack
              share={current ? 1 : (view.vehicle?.share ?? 0)}
              stops={shownStops(view.stops).map((one) => ({
                key: String(one.seq),
                name: nameOf(one, language),
                time: formatTime(one.arrivedAt ?? one.eta ?? one.plannedAt, i18n),
                state: isBehind(one) ? 'behind' : one.seq === nextSeq ? 'next' : 'ahead',
              }))}
            />
          </View>
          <Divider />
        </>
      ) : null}
      <DriverRow
        driver={ride.driver}
        vehicle={ride.vehicle}
        detail={booking.boardedAt ? interpolate(m.follow.boardedAt, { time: formatTime(booking.boardedAt, i18n) }) : undefined}
        aside={<ReachDriver bookingId={booking.id} name={ride.driver.firstName} />}
      />
      <SafetyTiles booking={booking} />
    </MapScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  regular: { fontWeight: '400' },
  part: { gap: spacing.md },
  pressed: { opacity: 0.7 },
  pin: { minWidth: 72, alignItems: 'center', paddingHorizontal: spacing.md, paddingVertical: 7, borderRadius: radius.md, backgroundColor: colors.tealBg },
  pinLabel: { fontSize: 10, lineHeight: 13, letterSpacing: 0.8 },
  digits: { fontWeight: '700', letterSpacing: 1.5, marginRight: -1.5 },
  progress: { height: 8, borderRadius: 4, overflow: 'hidden', backgroundColor: colors.line },
  done: { height: 8, borderRadius: 4, backgroundColor: colors.teal },
  tiles: { flexDirection: 'row', gap: 10 },
  fact: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: 10, minHeight: 55, paddingHorizontal: spacing.md, paddingVertical: spacing.sm, borderRadius: radius.button, backgroundColor: colors.bg },
  factAmber: { backgroundColor: colors.amberLight },
});
