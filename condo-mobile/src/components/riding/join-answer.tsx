/** P12a Waiting for the driver's answer (Figma 46:7) and P12b no seat after all (46:203): on the map of the ride that was asked for. */
import { useState } from 'react';
import { StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { useRideDetails, useUserId } from '@/api/bookings';
import { useRoutes } from '@/api/rides';
import { Notice } from '@/components/driver/parts';
import { MapScreen, pictureOf } from '@/components/map/map-screen';
import { AppText, Button, SeatIndicator, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { inTown } from '@/map/geo';
import { useMyPlace } from '@/map/my-place';
import { tripPicture, walkTo } from '@/map/trip';
import type { JoinState } from '@/riding/join';
import { seatsText, stopsAwayText } from '@/riding/texts';
import { useTick } from '@/running/hooks';
import { clockText, secondsLeft } from '@/running/timing';
import { colors } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useInFront } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

import { CancelSheet } from './cancel-sheet';
import { OtherRides, useOtherRides } from './other-rides';
import { DriverRow, Hint, SheetHead, StopChoice } from './sheet-parts';

/** Where the sheet begins, as a part of the screen (Figma: 432 and 472 of 844). */
const WAITING_TOP = 0.49;
const ENDED_TOP = 0.559;
/** As often as the server works out the arrival again. */
const POLL_MS = 15_000;

/** The ride as anybody sees it: where the vehicle is, as long as it is shown. */
function useAsked(booking: Booking, watching: boolean) {
  const { language } = useI18n();
  const inFront = useInFront();
  const { me } = useMyPlace();
  const routes = useRoutes();
  const { ride, pickup, dropoff, seats } = booking;
  const details = useRideDetails(ride.id, { pickupPlaceId: pickup.placeId, dropoffPlaceId: dropoff.placeId, seats }, () => (watching && inFront ? POLL_MS : false));
  const route = routes.data?.find((one) => one.id === ride.route.id);
  const stops = details.data?.stops.map((stop) => ({ id: stop.placeId, seq: stop.seq, ...stop.location })) ?? route?.locations.map((stop) => ({ id: stop.placeId, seq: stop.seq, ...stop.place.location })) ?? [];
  const here = me && inTown(me) ? me : null;
  const position = watching ? details.data?.position : null;
  const trip = tripPicture({
    line: details.data?.geometry.coordinates ?? route?.geometry?.coordinates,
    stops: stops.filter((stop) => stop.seq <= dropoff.seq),
    from: pickup.location,
    to: dropoff.location,
    vehicle: position,
    me: here,
    see: position ? 'meet' : 'all',
  });
  return { trip, here, details: details.data, names: [nameOf(pickup, language), nameOf(dropoff, language)] };
}

export function JoinWaiting({ booking, stale }: { booking: Booking; stale: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const userId = useUserId();
  const dev = useDevParams();
  const now = useTick();
  const [withdrawing, setWithdrawing] = useState(dev.open === 'cancel');
  const { trip, here, details, names } = useAsked(booking, true);
  const { ride, enRoute, pickup } = booking;
  const name = ride.driver.firstName;
  const left = booking.driverResponseExpiresAt ? secondsLeft(booking.driverResponseExpiresAt, now) : null;
  const over = left === 0;
  const arrival = enRoute?.estimatedPickupAt ?? pickup.at;
  const minutes = Math.max(0, Math.floor((Date.parse(arrival) - now) / 60_000));
  const walk = walkTo(here, pickup.location);
  const tag = interpolate(m.home.minutes, { minutes });
  const amount = formatMoney(booking.fare.payable, language);
  return (
    <>
      <MapScreen
        picture={pictureOf(trip, { from: { name: names[0], mark: 'next' }, to: { name: names[1] }, car: { label: `${m.follow.vehicle}. ${tag}`, tag } })}
        sheetTop={WAITING_TOP}
        footer={booking.cancellable && userId ? <Button variant="gray" label={m.join.withdraw} disabled={over} onPress={() => setWithdrawing(true)} /> : undefined}>
        <SheetHead above={<StatusPill dot label={m.join.sent} />} title={interpolate(m.join.waitingTitle, { name })} figure={amount} caption={names.join(' → ')} />
        {stale ? <Notice tone="warning" icon="wifiOff" body={interpolate(m.join.offline, { name })} /> : null}
        <View style={styles.part}>
          <AppText variant="labelStrong" color={colors.gray}>
            {m.join.boardAt}
          </AppText>
          <StopChoice
            selected
            title={names[0]}
            detail={interpolate(m.join.arrivesIn, { time: formatTime(arrival, i18n), minutes })}
            walk={walk ? interpolate(m.riding.minWalk, { minutes: walk }) : undefined}
          />
        </View>
        <DriverRow
          driver={{ ...ride.driver, rating: details?.driver.rating }}
          vehicle={ride.vehicle}
          detail={details ? interpolate(m.home.seatsLeft, { free: details.seatsAvailable, total: details.seatsTotal }) : undefined}
          aside={details ? <SeatIndicator total={details.seatsTotal} free={details.seatsAvailable} /> : undefined}
        />
        <View accessibilityRole="timer">
          <Hint icon="hourglass">{over ? `${m.join.timeUp}. ${m.join.timeUpBody}` : [left === null ? null : `${interpolate(m.join.timeLeft, { time: clockText(left) })}.`, interpolate(m.join.held, { name })].filter(Boolean).join(' ')}</Hint>
        </View>
        <AppText variant="small" color={colors.gray}>
          {[`${m.join.payIf}: ${amount} · ${seatsText(booking.seats, m)}.`, enRoute ? `${stopsAwayText(enRoute.stopsAway, m)}.` : null, m.join.canClose].filter(Boolean).join(' ')}
        </AppText>
      </MapScreen>
      {withdrawing && booking.cancellable && userId ? <CancelSheet booking={booking} userId={userId} onClose={() => setWithdrawing(false)} /> : null}
    </>
  );
}

export function JoinEnded({ booking, state }: { booking: Booking; state: Exclude<JoinState, 'waiting' | null> }) {
  const { m } = useI18n();
  const { trip, names } = useAsked(booking, false);
  const { seeAll } = useOtherRides(booking);
  const name = booking.ride.driver.firstName;
  const title = { rejected: interpolate(m.join.rejectedTitle, { name }), expired: m.join.expiredTitle, withdrawn: m.join.withdrawnTitle }[state];
  return (
    <MapScreen
      picture={pictureOf(trip, { from: { name: names[0], mark: 'next' }, to: { name: names[1] } })}
      sheetTop={ENDED_TOP}
      footer={<Button variant="secondary" label={m.riding.seeAll} onPress={seeAll} />}>
      <SheetHead above={<StatusPill dot tone="gray" label={m.join.released} />} title={title} />
      <OtherRides foot booking={booking} title={m.join.notCharged} />
      <AppText variant="small" color={colors.gray}>
        {m.join.once}
      </AppText>
    </MapScreen>
  );
}

const styles = StyleSheet.create({ part: { gap: 10 } });
