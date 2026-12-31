import { useState } from 'react';
import { Alert, Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { DriverRide, Route } from '@/api/ride-types';
import { useDriverProfile } from '@/api/driver';
import { useEarnings, useWallet } from '@/api/earnings';
import { useNewestMessages } from '@/api/messages';
import { queryClient } from '@/api/queries';
import { goOnline, rideKeys, useAvailability, useOnline, useRoutes, useUpcomingRides } from '@/api/rides';
import { Notice, Loading } from '@/components/driver/parts';
import { PublishNotice } from '@/components/driver/entry';
import { CashNotice } from '@/components/earnings/parts';
import { MapScreen, pictureOf, type MapPicture } from '@/components/map/map-screen';
import { NewPolicies } from '@/components/new-policies';
import { MapButton } from '@/components/riding/home-parts';
import { LoadFailed, Toggle } from '@/components/trips/parts';
import { PushNotice } from '@/components/messages/parts';
import { DemandCard } from '@/components/trips/demand-card';
import { NextTripCard, TripsByDay } from '@/components/trips/ride-cards';
import { AppText, Avatar, Button, EmptyState } from '@/components/ui';
import { useFreshDriverProfile } from '@/driver/use-application';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, greetingPeriod, isoDateInAddis } from '@/lib/format';
import { ADDIS, inTown, viewAround, type Spot } from '@/map/geo';
import { useMyPlace } from '@/map/my-place';
import { tripPicture } from '@/map/trip';
import { running } from '@/riding/matching';
import { usePosition } from '@/running/hooks';
import { useSession } from '@/session/session';
import { colors, shadow, spacing } from '@/theme/tokens';
import { useFresh, useNow } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';
import { isTimeToRun, tripsAhead } from '@/trips/view';

const LATER = 4;
/** Where the sheet begins, as a part of the screen above the tab bar (Figma D02: 278 of 760). */
const SHEET_TOP = 0.366;
const rereadDemand = () => queryClient.invalidateQueries({ queryKey: rideKeys.demand });

/**
 * D02 Driver home (Figma 23:124, 72:1697, 72:1740, 87:680, 94:1182): the map with the way of the next trip; on the sheet that
 * trip, where riders need seats, the trips after it and publishing.
 */
export default function DriverToday() {
  const { m, language } = useI18n();
  const router = useRouter();
  const { session, canPublish } = useSession();
  const now = useNow();
  // Keeps the role and publishing permission in step with the server while driving.
  const profile = useFreshDriverProfile();
  const query = useUpcomingRides();
  const wallet = useWallet();
  const today = isoDateInAddis(now);
  const earned = useEarnings('DAY', today, null);
  useFresh(query.refetch);
  useFresh(profile.refetch);
  useFresh(wallet.refetch);
  useFresh(earned.refetch);
  useFresh(rereadDemand);

  const greeting = { morning: m.home.greetingMorning, afternoon: m.home.greetingAfternoon, evening: m.home.greetingEvening }[greetingPeriod(now)];
  const name = session.status === 'signedIn' ? session.user.firstName : null;
  const trips = tripsAhead(query.data ?? []);
  const [next, ...others] = trips;
  const count = trips.filter((ride) => isoDateInAddis(ride.departureAt) === today).length;
  const picture = usePicture(next);
  const online = useOnline();

  return (
    <MapScreen gray picture={picture} sheetTop={SHEET_TOP} banner={<Head name={name ?? ''} />}>
      <NewPolicies hold={!query.data || trips.some((ride) => isTimeToRun(ride, now))} />
      <View style={styles.hello}>
        <View style={styles.flex}>
          <AppText variant="title" accessibilityRole="header">
            {name ? `${greeting}, ${name}` : greeting}
          </AppText>
          <AppText variant="caption" color={colors.gray}>
            {count === 0 ? m.trips.greetingNone : count === 1 ? m.trips.greetingCountOne : interpolate(m.trips.greetingCount, { count })}
          </AppText>
        </View>
        {earned.data ? (
          <Pressable accessibilityRole="button" accessibilityLabel={`${m.trips.today}: ${formatMoney(earned.data.net, language)}`} hitSlop={8} onPress={() => router.navigate('/earnings')} style={styles.earned}>
            <AppText variant="small" color={colors.gray}>
              {m.trips.today}
            </AppText>
            <AppText variant="heading" color={colors.teal} style={styles.bold}>
              {formatMoney(earned.data.net, language)}
            </AppText>
          </Pressable>
        ) : null}
      </View>

      <View style={styles.cards}>
        <PublishNotice />
        {online ? null : <Notice tone="warning" icon="live" title={m.trips.offline} body={m.trips.offlineJoins} />}
        <CashNotice />
        <PushNotice driving />
        {query.data ? (
          <>
            {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
            {next ? <NextTripCard ride={next} now={now} /> : <EmptyState icon="car" title={m.trips.noneTitle} body={m.trips.noneBody} />}
          </>
        ) : query.isError ? (
          <LoadFailed title={m.trips.loadFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
        ) : (
          <Loading />
        )}
        {canPublish ? <DemandCard now={now} /> : null}
        {canPublish && query.data && !next ? <Button variant="secondary" icon="plus" label={m.trips.publish} onPress={() => router.push('/driving/publish')} /> : null}
        <TripsByDay rides={others.slice(0, LATER)} now={now} />
        {others.length > LATER ? <Button variant="ghost" label={m.trips.allTrips} onPress={() => router.push('/trips')} /> : null}
        {canPublish && next ? <Button variant="white" icon="plus" label={m.trips.publish} onPress={() => router.push('/driving/publish')} /> : null}
      </View>
    </MapScreen>
  );
}

/** Where the driver is; the way of the next trip, or all the stops while there is none. */
function usePicture(next: DriverRide | undefined): MapPicture {
  const { language } = useI18n();
  const routes = running(useRoutes().data);
  const { me } = useMyPlace();
  const shared = usePosition();
  const at = shared ?? me ?? null;
  const here = at && inTown(at) ? at : null;
  return (next && wayOf(next, routes, here)) ?? town(routes, here, language);
}

function wayOf(ride: DriverRide, routes: Route[], vehicle: Spot | null): MapPicture | null {
  const route = routes.find(({ id }) => id === ride.route.id);
  const stops = ride.stops.flatMap(({ seq, placeId }) => {
    const spot = route?.locations.find((one) => one.placeId === placeId)?.place.location;
    return spot ? [{ id: String(seq), lat: spot.lat, lng: spot.lng }] : [];
  });
  if (stops.length < 2) return null;
  return pictureOf(tripPicture({ line: route?.geometry?.coordinates, stops, from: stops[0], to: stops[stops.length - 1], vehicle, see: 'all' }), {});
}

function town(routes: Route[], me: Spot | null, language: 'en' | 'am'): MapPicture {
  const stops = [...new Map(routes.flatMap((route) => route.locations.map((stop) => [stop.placeId, stop] as const))).values()];
  return { box: viewAround(me ?? ADDIS, []), focus: `town ${me !== null}`, stops: stops.map(({ placeId, place }) => ({ id: placeId, name: nameOf(place, language), ...place.location })), cars: [], me };
}

/** Over the map: whether new riders can ask to join on the way, new messages, and themselves. */
function Head({ name }: { name: string }) {
  const { m } = useI18n();
  const router = useRouter();
  const availability = useAvailability();
  useFresh(availability.refetch);
  const online = availability.data?.online;
  const [busy, setBusy] = useState(false);
  const change = async (on: boolean) => {
    setBusy(true);
    try {
      await goOnline(on);
    } catch {
      Alert.alert(on ? m.trips.onlineFailed : m.trips.offlineFailed, m.trips.availabilityFailed);
    } finally {
      setBusy(false);
    }
  };
  const newest = useNewestMessages();
  useFresh(newest.refetch);
  const profile = useDriverProfile();
  const unread = Boolean(newest.data?.unread);
  return (
    <View style={styles.head} pointerEvents="box-none">
      {online === undefined ? null : (
        <View style={styles.state}>
          <View style={[styles.dot, !online && styles.dotOff]} />
          <AppText variant="labelStrong" numberOfLines={1} style={styles.shrink}>
            {online ? m.trips.online : m.trips.offline}
          </AppText>
          <Toggle label={m.trips.onlineLabel} hint={m.trips.onlineHint} value={online} disabled={busy} onChange={(on) => void change(on)} />
        </View>
      )}
      <View style={styles.space} pointerEvents="none" />
      <MapButton icon="bell" label={unread ? m.home.messagesNew : m.home.messages} dot={unread} onPress={() => router.push('/messages')} />
      <Pressable accessibilityRole="button" accessibilityLabel={m.tabs.account} onPress={() => router.navigate('/profile')} style={styles.me}>
        <Avatar name={name || '·'} photoId={profile.data?.photoId} size={40} />
      </Pressable>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shrink: { flexShrink: 1 },
  bold: { fontWeight: '700' },
  hello: { flexDirection: 'row', alignItems: 'flex-end', gap: spacing.md },
  earned: { alignItems: 'flex-end' },
  cards: { gap: 14 },
  head: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  state: { flexShrink: 1, height: 44, flexDirection: 'row', alignItems: 'center', gap: 10, paddingHorizontal: 14, borderRadius: 22, backgroundColor: colors.white, ...shadow.float },
  dot: { width: 10, height: 10, borderRadius: 5, backgroundColor: colors.online },
  dotOff: { backgroundColor: colors.gray },
  space: { flex: 1 },
  me: { width: 44, height: 44, borderRadius: 22, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.white, ...shadow.float },
});
