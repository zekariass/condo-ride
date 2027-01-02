import { useState } from 'react';
import { Share, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { ApiError } from '@/api/client';
import type { BlockPickup } from '@/api/booking-types';
import { useRideDetails, type Section } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { MapScreen, pictureOf } from '@/components/map/map-screen';
import { RepeatLink, useRepeatForm } from '@/components/repeats/parts';
import { BlockPicker } from '@/components/riding/block-picker';
import { MapButton } from '@/components/riding/home-parts';
import { JoinRide } from '@/components/riding/join-ride';
import { PartHead, StopsLine } from '@/components/riding/parts';
import { RideDriverCard, SeatsRow, StopsSheet, type RideViewProps } from '@/components/riding/ride-parts';
import { SheetHead, StopChoice } from '@/components/riding/sheet-parts';
import { LinkCard, LoadFailed } from '@/components/trips/parts';
import { AppText, Button, EmptyState, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { inTown } from '@/map/geo';
import { useMyPlace } from '@/map/my-place';
import { kilometres, tripPicture, walkTo } from '@/map/trip';
import { atBlock, blockFor, blockParams } from '@/riding/block';
import { isOnTheWay } from '@/riding/join';
import { MAX_SEATS } from '@/riding/search';
import { conditionText, freeUntilText, notBookableText, seatsText, sentence, together, walkMinutes, worthWalking } from '@/riding/texts';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useInFront, useNow } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

/** As often as the server works out the arrival again. */
const JOIN_POLL_MS = 15_000;
/** Others book too. */
const POLL_MS = 60_000;
/** Where the sheet begins, as a part of the screen (Figma: 340 of 844). */
const SHEET_TOP = 0.403;

/** P06 One ride (Figma 17:2): its way on the map, when, with whom, where to get on, seats and what cancelling costs. P12 when it has already left. */
export default function RideScreen() {
  const params = useLocalSearchParams<{ id: string; pickup?: string; dropoff?: string; seats?: string }>();
  const dev = useDevParams();
  return <Loaded key={`${params.id}${dev.link ?? ''}`} {...params} />;
}

function Loaded({ id, pickup, dropoff, seats }: { id: string; pickup?: string; dropoff?: string; seats?: string }) {
  const { m } = useI18n();
  const router = useRouter();
  const [section, setSection] = useState<Section>({
    ...(pickup && dropoff ? { pickupPlaceId: pickup, dropoffPlaceId: dropoff } : {}),
    seats: Math.min(MAX_SEATS, Math.max(1, Number(seats) || 1)),
  });
  const inFront = useInFront();
  const query = useRideDetails(id, section, (ride) => (inFront && ride ? (isOnTheWay(ride) ? JOIN_POLL_MS : POLL_MS) : false));
  useFresh(query.refetch);
  if (query.data && !(query.isError && query.isPlaceholderData)) {
    const Shown = isOnTheWay(query.data) ? JoinRide : Ride;
    return <Shown ride={query.data} section={section} busy={query.isPlaceholderData} stale={query.isError} onSection={setSection} />;
  }
  const code = query.error instanceof ApiError ? query.error.code : null;
  return (
    <StepScreen title={m.riding.rideTitle}>
      {code === 'NOT_FOUND' ? (
        <>
          <EmptyState icon="car" title={m.riding.unavailableTitle} body={m.riding.unavailableBody} />
          <Button variant="secondary" label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
        </>
      ) : code === 'VALIDATION_FAILED' && section.pickupPlaceId ? (
        // The ride does not serve these stops in this order: show the whole ride, to choose again.
        <>
          <EmptyState icon="route" title={m.riding.stopsTitle} body={m.riding.stopsBody} />
          <Button variant="secondary" label={m.riding.chooseStops} onPress={() => setSection({ seats: section.seats })} />
        </>
      ) : code === 'FARE_NOT_AVAILABLE' ? (
        <>
          <EmptyState icon="cash" title={m.riding.noFareTitle} body={m.riding.noFareBody} />
          {section.pickupPlaceId ? <Button variant="secondary" label={m.riding.chooseStops} onPress={() => setSection({ seats: section.seats })} /> : null}
          <Button variant={section.pickupPlaceId ? 'soft' : 'secondary'} label={m.riding.otherRides} onPress={() => router.dismissTo('/')} />
        </>
      ) : query.isError ? (
        <LoadFailed title={m.riding.rideFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Ride({ ride, section, busy, stale, onSection }: RideViewProps) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const dev = useDevParams();
  const { me } = useMyPlace();
  const { searchId, weekdays } = useLocalSearchParams<{ searchId?: string; weekdays?: string }>();
  const repeat = useRepeatForm();
  const [choosing, setChoosing] = useState(dev.open === 'stops');
  const [wanted, setWanted] = useState<BlockPickup | null>(null);
  const [placing, setPlacing] = useState(dev.open === 'block');
  const seats = section.seats ?? 1;
  const { pickup, dropoff, stops, waitMinutes } = ride;
  const [online, payable] = [ride.paymentMethods.includes('GATEWAY'), ride.paymentMethods.length > 0];
  const refused = ride.bookable
    ? payable
      ? null
      : { title: m.pay.noWayTitle, body: m.pay.noWayBody }
    : notBookableText(ride.notBookableReason, m);
  const condition = ride.conditionalDeparture ? conditionText(ride.conditionalDeparture, m, i18n) : null;
  // Every weekday, as they searched for: only a repeating trip of the driver can be, and always from the stop.
  const repeats = !!weekdays && ride.repeatable;
  const offer = (!repeats && ride.blockPickup) || null;
  const block = blockFor(wanted, pickup.location, offer);
  const pickupAt = block && offer ? atBlock(pickup.at, offer) : pickup.at;
  const total = block && offer ? { ...ride.total, amountMinor: ride.total.amountMinor + offer.surcharge.amountMinor } : ride.total;
  const policy = ride.cancellationPolicy;
  const neverCosts = policy.cashFree && !online;
  const free = neverCosts || Date.parse(pickupAt) - policy.freeUntilMinutes * 60_000 > now.getTime();

  const here = me && inTown(me) ? me : null;
  const trip = tripPicture({
    line: ride.geometry.coordinates,
    stops: stops.filter((stop) => stop.seq >= pickup.seq && stop.seq <= dropoff.seq).map((stop) => ({ id: stop.placeId, ...stop.location })),
    from: pickup.location,
    to: dropoff.location,
    me: here,
    homes: block ? [{ id: `${block.location.lat},${block.location.lng}`, label: block.label, ...block.location }] : [],
    see: 'all',
  });
  const [names, times] = [[pickup, dropoff].map((stop) => nameOf(stop, language)), [pickupAt, dropoff.at].map((at) => formatTime(at, i18n))];
  const atStop = formatTime(pickup.at, i18n);
  const picture = pictureOf(trip, { from: { name: names[0], detail: block ? atStop : interpolate(m.riding.atPickup, { time: atStop }), mark: 'own' }, to: { name: names[1], detail: times[1] } });

  const day = isoDateInAddis(pickup.at);
  const minutes = Math.max(1, Math.round((Date.parse(dropoff.at) - Date.parse(pickupAt)) / 60_000));
  const walk = walkTo(here, pickup.location) ?? (worthWalking(pickup.walkMeters) ? walkMinutes(pickup.walkMeters) : null);
  const waits = waitMinutes > 0 ? interpolate(m.riding.waitsUpTo, { minutes: waitMinutes }) : null;
  const price = formatMoney(ride.farePerSeat, language);

  const select = (pickupPlaceId: string, dropoffPlaceId: string) => onSection({ pickupPlaceId, dropoffPlaceId, seats });
  const setSeats = (next: number) => onSection({ pickupPlaceId: pickup.placeId, dropoffPlaceId: dropoff.placeId, seats: next });
  const share = () =>
    void Share.share({ message: interpolate(m.riding.shareText, { way: names.join(' → '), when: `${dayText(day, now, m, i18n)} ${atStop}`, price }) }).catch(() => undefined);
  const from = { rideId: ride.rideId, pickup: pickup.placeId, dropoff: dropoff.placeId, seats };
  const once = () =>
    router.push({
      pathname: '/riding/confirm',
      params: {
        rideId: ride.rideId,
        pickup: pickup.placeId,
        dropoff: dropoff.placeId,
        seats: String(seats),
        seen: String(total.amountMinor),
        ...blockParams(block),
        ...(searchId ? { searchId } : {}),
      },
    });

  return (
    <>
      <MapScreen
        picture={picture}
        sheetTop={SHEET_TOP}
        right={<MapButton icon="share" label={m.riding.share} onPress={share} />}
        footer={
          <View style={styles.footer}>
            <View style={styles.flex}>
              <AppText variant="figure" numberOfLines={1} adjustsFontSizeToFit>
                {busy ? '…' : formatMoney(total, language)}
              </AppText>
              <AppText variant="small" color={colors.gray}>
                {[seatsText(seats, m), free ? m.riding.freeCancel : null].filter(Boolean).join(' · ')}
              </AppText>
            </View>
            <View style={styles.book}>
              <Button variant="secondary" label={repeats ? m.riding.chooseDays : seats === 1 ? m.riding.book : m.riding.bookSeats} loading={busy} disabled={refused !== null || stale} onPress={repeats ? () => repeat({ ...from, weekdays: true }) : once} />
            </View>
          </View>
        }>
        <SheetHead
          above={
            day === isoDateInAddis(now) ? null : (
              <AppText variant="captionStrong" color={colors.teal}>
                {dayText(day, now, m, i18n)}
              </AppText>
            )
          }
          title={times.join(' → ')}
          below={
            <View style={styles.route}>
              <StatusPill label={ride.route.code} />
              <AppText variant="caption" color={colors.gray} style={styles.shrink}>
                {[nameOf(ride.route, language), together(interpolate(m.home.minutes, { minutes })), together(interpolate(m.riding.km, { count: kilometres(trip.line) }))].join(' · ')}
              </AppText>
            </View>
          }
          figure={price}
          caption={m.trips.perSeat}
        />
        {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
        {refused && !busy ? <Notice tone="danger" title={refused.title} body={refused.body} /> : null}
        {condition ? <Notice tone="warning" title={condition.title} body={`${condition.body} ${m.riding.conditionNoCharge}`} /> : null}

        {weekdays && !ride.repeatable ? <Notice title={m.riding.onceTitle} body={m.riding.onceBody} /> : null}

        <RideDriverCard ride={ride} />

        <View style={styles.part}>
          <PartHead title={offer ? m.riding.pickupHow : m.riding.yourPickup} action={m.trips.change} onPress={() => setChoosing(true)} />
          <StopChoice
            icon="walk"
            selected={!block}
            onPress={offer ? () => setWanted(null) : undefined}
            title={interpolate(m.riding.atStop, { stop: names[0] })}
            detail={sentence([walk ? interpolate(m.riding.minWalk, { minutes: walk }) : null, waits])}
            note={m.riding.included}
          />
          {offer ? (
            <StopChoice
              icon="home"
              selected={!!block}
              onPress={() => setPlacing(true)}
              title={block ? interpolate(m.riding.fromMyBlockAt, { block: block.label }) : m.riding.fromMyBlock}
              detail={block ? interpolate(m.riding.blockThere, { time: times[0] }) : interpolate(m.riding.blockUpTo, { metres: offer.maxDistanceMetres, minutes: offer.minutesBefore })}
              note={`+${formatMoney(offer.surcharge, language)}`}
            />
          ) : null}
        </View>

        <SeatsRow ride={ride} seats={seats} onSeats={setSeats} />

        <View style={styles.part}>
          <PartHead title={m.riding.routeStops} />
          <StopsLine stops={stops} from={pickup.seq} to={dropoff.seq} />
        </View>

        {ride.repeatable ? repeats ? <LinkCard outlined icon="ticket" title={m.riding.onlyOnce} detail={dayText(day, now, m, i18n)} onPress={once} /> : <RepeatLink outlined from={from} /> : null}

        <View style={styles.part}>
          <PartHead title={m.riding.cancelling} />
          <AppText variant="caption" color={colors.gray}>
            {[
              freeUntilText(pickupAt, policy.freeUntilMinutes, now, m, i18n),
              neverCosts ? m.riding.cashNoFee : interpolate(m.riding.feeAfter, { percent: policy.feePercent }),
              // Both ways to pay: only the one online can cost something.
              online && policy.cashFree && ride.paymentMethods.includes('CASH') ? m.riding.cashNoFee : null,
            ].filter(Boolean).join(' ')}
          </AppText>
        </View>
      </MapScreen>
      {placing && offer ? (
        <BlockPicker
          stop={pickup}
          offer={offer}
          chosen={block ?? wanted}
          me={here}
          onClose={() => setPlacing(false)}
          onSelect={(chosen) => {
            setWanted(chosen);
            setPlacing(false);
          }}
        />
      ) : null}
      {choosing ? <StopsSheet ride={ride} onSelect={select} onClose={() => setChoosing(false)} /> : null}
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shrink: { flexShrink: 1 },
  route: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  part: { gap: 10 },
  footer: { flexDirection: 'row', alignItems: 'center', gap: spacing.lg },
  book: { width: 170 },
});
