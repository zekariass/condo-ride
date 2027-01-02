/** P12 Asking to join a ride that has already left (Figma 20:79): where the vehicle is, and where they can still get on. The driver decides: nothing here speaks of a booking. */
import { useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import type { Money, PassengerRideStop, QuoteRequest } from '@/api/booking-types';
import { useUserId } from '@/api/bookings';
import { Notice } from '@/components/driver/parts';
import { MapScreen, pictureOf } from '@/components/map/map-screen';
import { AppText, Button, SeatIndicator, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { inTown } from '@/map/geo';
import { useMyPlace } from '@/map/my-place';
import { tripPicture, walkTo } from '@/map/trip';
import { methodFor, type PaymentMethod } from '@/riding/paying';
import { bookingRefusal, notBookableText, seatsFreeText } from '@/riding/texts';
import { useBookingForm } from '@/riding/use-booking-form';
import { rideSearchStore } from '@/storage/ride-search';
import { colors } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useNow } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

import { PartHead, Section } from './parts';
import { PaymentChoice } from './pay-parts';
import { SeatsRow, StopsSheet, type RideViewProps } from './ride-parts';
import { DriverRow, Hint, SheetHead, StopChoice } from './sheet-parts';

/** Where the sheet begins, as a part of the screen (Figma: 358 of 844). */
const SHEET_TOP = 0.424;
const SHOWN = 3;
/** As the server: closer than this the driver has no time to answer. */
const TOO_CLOSE_MS = 3 * 60_000;

export function JoinRide(props: RideViewProps) {
  const userId = useUserId();
  const dev = useDevParams();
  const { ride, section, onSection } = props;
  const [choosing, setChoosing] = useState(dev.open === 'stops');
  if (!userId) return null;
  return (
    <>
      {/* Other stops or seats have another fare: the form starts again, and the sheet stays open. */}
      <Form key={[ride.pickup.placeId, ride.dropoff.placeId, section.seats].join()} {...props} userId={userId} onChoose={() => setChoosing(true)} />
      {choosing ? (
        <StopsSheet ride={ride} onSelect={(pickupPlaceId, dropoffPlaceId) => onSection({ pickupPlaceId, dropoffPlaceId, seats: section.seats })} onClose={() => setChoosing(false)} />
      ) : null}
    </>
  );
}

function Form({ ride, section, busy, stale, onSection, userId, onChoose }: RideViewProps & { userId: string; onChoose: () => void }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const { me } = useMyPlace();
  const { searchId } = useLocalSearchParams<{ searchId?: string }>();
  const [pending] = useState(() => rideSearchStore.attempt(userId));
  const seats = section.seats ?? 1;
  const name = ride.driver.firstName;
  const request: QuoteRequest = { rideId: ride.rideId, pickupPlaceId: ride.pickup.placeId, dropoffPlaceId: ride.dropoff.placeId, seats };
  const [wanted, setWanted] = useState<PaymentMethod | null>(null);
  const way = methodFor(ride.paymentMethods, wanted);
  const open = ride.bookable && !!way;
  const form = useBookingForm({ request, seen: ride.total, method: way ?? 'GATEWAY', pending, searchId, userId, asking: true, ready: open && !busy });
  const { quote, agreed, changed, unanswered, method, sending, quoting, problem } = form;

  const refusal = problem ? bookingRefusal(problem.error, problem.sent, m, true) : null;
  // A request without an answer matters more than what the ride says by now: it may be the reason for that.
  const closed = open || busy || sending || problem?.sent ? null : way || ride.notBookableReason ? notBookableText(ride.notBookableReason, m) : { title: m.pay.noWayTitle, body: m.pay.noWayBody };
  const money = (value: Money) => formatMoney(value, language);
  const enRoute = ride.enRoute;
  const others = <Button variant="soft" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />;

  const footer = closed ? (
    ride.notBookableReason === 'ALREADY_ASKED' ? (
      <Button variant="secondary" label={m.riding.seeBookings} onPress={() => router.dismissTo('/rides')} />
    ) : (
      <>
        {ride.notBookableReason === 'CASH_NOT_AVAILABLE' ? null : <Button variant="secondary" label={m.join.laterStop} onPress={onChoose} />}
        {others}
      </>
    )
  ) : refusal?.help === 'rides' ? (
    <Button variant="secondary" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
  ) : refusal?.help === 'booking' ? (
    <Button variant="secondary" label={m.riding.seeBookings} onPress={() => router.dismissTo('/rides')} />
  ) : refusal ? (
    <Button variant="secondary" label={m.common.retry} loading={quoting} onPress={quote ? form.submit : form.askQuote} />
  ) : !quote ? (
    <Button variant="secondary" label={m.join.gettingFare} loading />
  ) : (
    <>
      <Button
        variant="secondary"
        icon="send"
        label={interpolate(changed ? m.join.agree : m.join.button, { amount: money(quote.payable) })}
        loading={sending || quoting}
        disabled={stale || busy}
        onPress={form.submit}
      />
      {changed ? <Button variant="soft" label={m.join.doNotAsk} disabled={sending} onPress={() => (router.canGoBack() ? router.back() : router.replace('/'))} /> : null}
    </>
  );

  // ---- the map
  const here = me && inTown(me) ? me : null;
  const [names, pickupAt] = [[ride.pickup, ride.dropoff].map((stop) => nameOf(stop, language)), Date.parse(ride.pickup.at)];
  const trip = tripPicture({
    line: ride.geometry.coordinates,
    stops: ride.stops.filter((stop) => stop.seq <= ride.dropoff.seq).map((stop) => ({ id: stop.placeId, ...stop.location, behind: !!enRoute && stop.seq < ride.pickup.seq - enRoute.stopsAway })),
    from: ride.pickup.location,
    to: ride.dropoff.location,
    vehicle: ride.position,
    me: here,
    see: ride.position ? 'meet' : 'all',
  });
  const free = seatsFreeText(ride.seatsAvailable, m);
  const tag = enRoute ? interpolate(m.join.tag, { seats: free, minutes: enRoute.waitingTimeMinutes }) : undefined;
  const picture = pictureOf(trip, { from: { name: names[0], mark: 'next' }, to: { name: names[1] }, car: { label: [m.follow.vehicle, tag].filter(Boolean).join('. '), tag } });

  // ---- where they can still get on: the others follow as planned from when it reaches the one asked about
  const chosen = ride.stops.find((stop) => stop.seq === ride.pickup.seq);
  const arrival = (stop: PassengerRideStop) => (chosen ? pickupAt + Date.parse(stop.plannedDepartureAt) - Date.parse(chosen.plannedDepartureAt) : pickupAt);
  const reachable = enRoute
    ? ride.stops.filter((stop) => stop.seq === ride.pickup.seq || (stop.pickup && stop.seq < ride.dropoff.seq && stop.seq >= ride.pickup.seq - enRoute.stopsAway && arrival(stop) - now.getTime() > TOO_CLOSE_MS))
    : [];
  const at = reachable.findIndex((stop) => stop.seq === ride.pickup.seq);
  const offered = reachable.slice(Math.max(0, Math.min(at, reachable.length - SHOWN)), Math.max(at + 1, Math.min(at, reachable.length - SHOWN) + SHOWN));

  return (
    <MapScreen picture={picture} sheetTop={SHEET_TOP} footer={footer}>
      <SheetHead
        above={<StatusPill dot label={m.join.live} />}
        title={m.join.title}
        figure={money(ride.farePerSeat)}
        caption={names.join(' → ')}
      />
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {closed ? <Notice tone="danger" title={closed.title} body={closed.body} /> : null}
      {refusal ? <Notice tone={refusal.tone} icon={refusal.icon} title={refusal.title} body={refusal.body} /> : null}
      {changed && agreed && quote && !refusal ? (
        <Notice tone="warning" title={m.riding.fareChangedTitle} body={interpolate(m.join.fareChangedBody, { before: money(agreed), now: money(quote.payable) })} />
      ) : null}

      <View style={styles.part}>
        <PartHead title={offered.length > 0 ? m.join.chooseBoard : m.riding.yourStops} action={m.trips.change} onPress={onChoose} />
        {offered.length > 0 ? (
          <View style={styles.part} accessibilityRole="radiogroup">
            {offered.map((stop) => {
              const minutes = walkTo(here, stop.location);
              return (
                <StopChoice
                  key={stop.seq}
                  title={nameOf(stop, language)}
                  detail={interpolate(m.join.arrivesIn, { time: formatTime(new Date(arrival(stop)), i18n), minutes: Math.max(0, Math.floor((arrival(stop) - now.getTime()) / 60_000)) })}
                  walk={minutes ? interpolate(m.riding.minWalk, { minutes }) : undefined}
                  selected={stop.seq === ride.pickup.seq}
                  onPress={stop.seq === ride.pickup.seq ? undefined : () => onSection({ pickupPlaceId: stop.placeId, dropoffPlaceId: ride.dropoff.placeId, seats })}
                />
              );
            })}
          </View>
        ) : (
          <Section from={ride.pickup} to={ride.dropoff} times={false} />
        )}
      </View>

      <DriverRow
        driver={ride.driver}
        vehicle={ride.vehicle}
        detail={interpolate(m.home.seatsLeft, { free: ride.seatsAvailable, total: ride.seatsTotal })}
        aside={<SeatIndicator total={ride.seatsTotal} free={ride.seatsAvailable} />}
      />
      {closed ? null : (
        <>
          <Hint icon="hourglass">{interpolate(m.join.noteShort, { name })}</Hint>
          <SeatsRow ride={ride} seats={seats} onSeats={(next) => onSection({ pickupPlaceId: ride.pickup.placeId, dropoffPlaceId: ride.dropoff.placeId, seats: next })} />
          {ride.paymentMethods.length > 1 && !unanswered ? <PaymentChoice methods={ride.paymentMethods} chosen={method} onChoose={setWanted} disabled={sending} /> : null}
          <AppText variant="small" color={colors.gray}>
            {[quote ? interpolate(method === 'GATEWAY' ? m.join.payOnline : m.join.payLater, { amount: money(quote.payable), name }) : null, m.join.once].filter(Boolean).join(' ')}
          </AppText>
        </>
      )}
    </MapScreen>
  );
}

const styles = StyleSheet.create({ part: { gap: 10 } });
