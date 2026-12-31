import { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, Linking, Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { useFocusEffect, useRouter } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import type { TimelineRide } from '@/api/booking-types';
import type { Route } from '@/api/ride-types';
import { bookingKeys, usePeak, useTimelines, useUpcomingBookings, useUserId, useUsualRide } from '@/api/bookings';
import { useNewestMessages } from '@/api/messages';
import { queryClient } from '@/api/queries';
import { useRoutes } from '@/api/rides';
import { Loading, Notice } from '@/components/driver/parts';
import { CityMap, type CityMapRef, type MapCar, type MapStop } from '@/components/map/city-map';
import { MapSheet, type MapSheetRef } from '@/components/map/map-sheet';
import { MapSource } from '@/components/map/map-source';
import { MapButton, PeakPill, PlaceBox, RideCardSpace, SectionHead } from '@/components/riding/home-parts';
import { BookingCard, DepartureRow } from '@/components/riding/parts';
import { PlacePicker } from '@/components/riding/place-picker';
import { RIDE_CARD, RideCard } from '@/components/riding/ride-card';
import { PeakRow, UsualRideCard } from '@/components/riding/usual-ride';
import { NewPolicies } from '@/components/new-policies';
import { Divider, LinkCard, LoadFailed } from '@/components/trips/parts';
import { AppText, Card, Chip, EmptyState, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { greetingPeriod } from '@/lib/format';
import { ADDIS, distanceM, inTown, onRoad, viewAround } from '@/map/geo';
import { useMyPlace } from '@/map/my-place';
import { followable } from '@/riding/follow';
import { departuresAhead, isNear, nearestFirst, peakPill, routeToOpen } from '@/riding/home-route';
import { toParam } from '@/riding/params';
import { newSearch, type PlaceRef } from '@/riding/search';
import { useSession } from '@/session/session';
import { lowData } from '@/storage/low-data';
import { rideSearchStore, type SavedPlaces } from '@/storage/ride-search';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { useFresh, useInFront, useNow } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

const CARDS = 8;
const DEPARTURES = 6;
/** Worth moving the map again for. */
const MOVED_M = 100;
const LATE_MS = 3 * 3_600_000;
/** Where the sheet begins, as a part of the screen above the tab bar (Figma P03: 269 of 760). */
const SHEET_TOP = 0.354;
const rereadTimelines = () => queryClient.invalidateQueries({ queryKey: bookingKeys.timelines });

/**
 * P03 Home (Figma 15:4): the live map with the stops, the cars that can be joined and the passenger; over it a sheet with
 * where to, the saved places, the next ride booked and the rides near them. Further down the sheet: the usual ride to
 * book again (94:2) and all departures of a route.
 */
export default function Home() {
  const i18n = useI18n();
  const { m, language } = i18n;
  const insets = useSafeAreaInsets();
  const { session } = useSession();
  const router = useRouter();
  const userId = useUserId();
  const now = useNow();
  const inFront = useInFront();
  const { me, locate } = useMyPlace();
  const newest = useNewestMessages();
  const upcoming = useUpcomingBookings();
  const routes = useRoutes();
  const [chosen, setChosen] = useState<string>();
  const [asking, setAsking] = useState<keyof SavedPlaces | null>(null);
  const [height, setHeight] = useState(0);
  const map = useRef<CityMapRef>(null);
  const sheet = useRef<MapSheetRef>(null);
  const allAt = useRef(0);
  // The person's own view of the map is not taken from them.
  const settled = useRef(false);
  // What the phone remembers changes on other screens.
  const [kept, setKept] = useState(() => remembered(userId));
  useFocusEffect(useCallback(() => setKept(remembered(userId)), [userId]));

  // A late ride stays here until it has ended; the phone's own copy cannot know that for ever.
  const next = upcoming.bookings?.find((booking) => Date.parse(booking.dropoff.at) + LATE_MS > now.getTime());
  const active = (routes.data ?? []).filter((route) => route.status === 'ACTIVE' && route.locations.length > 1);
  const order = [...new Set([kept.routeId, next?.ride.route.id, ...active.map((route) => route.id)])].filter((id): id is string => active.some((route) => route.id === id));
  const timelines = useTimelines(order, inFront);
  const ahead = timelines.map((timeline) => departuresAhead(timeline.data ?? [], now.getTime()));
  // A route that cannot be read does not keep another one with departures from being shown.
  const counts = timelines.map((timeline, i) => (timeline.isPending ? null : ahead[i].length));
  const { routeId: usual, waiting } = routeToOpen(order, counts, chosen);
  // Comes first in the row, where it can be seen; choosing another one does not move them.
  const lead = routeToOpen(order, counts).routeId;
  const shown = usual ? order.indexOf(usual) : -1;
  const timeline = timelines[shown];
  const departures = (ahead[shown] ?? []).slice(0, DEPARTURES);
  const { data: peaks } = usePeak(usual);
  // It may have ended since it was read.
  const peak = peaks?.next && Date.parse(peaks.next.end) > now.getTime() ? peaks.next : null;
  const pill = peak && peakPill(peak, now, m, i18n);
  const again = useUsualRide();
  const offer = again.data?.offer && Date.parse(again.data.offer.ride.pickup.at) > now.getTime() ? again.data.offer : null;
  useFresh(upcoming.query.refetch);
  useFresh(again.refetch);
  // Positions and seats change: read again when the screen comes back to the front.
  useFresh(rereadTimelines);

  const here = me && inTown(me) ? me : null;
  const all = ahead.flat();
  // Not the ones they already have a seat on.
  const booked = new Set(upcoming.bookings?.map((booking) => booking.ride.id));
  const nearby = nearestFirst(all.filter((ride) => !booked.has(ride.rideId)), here).slice(0, CARDS);
  const reading = routes.isPending || (all.length === 0 && timelines.some((one) => one.isPending));
  const failed = routes.isError && !routes.data ? routes : timeline?.isError && !timeline.data ? timeline : null;
  const nothing = !reading && !failed && all.length === 0;

  const stops: MapStop[] = [...new Map(active.flatMap((route) => route.locations.map((stop) => [stop.placeId, stop] as const))).values()].map(({ placeId, place }) => ({
    id: placeId,
    name: nameOf(place, language),
    ...place.location,
  }));
  const cars: MapCar[] = order.flatMap((routeId, i) => {
    const line = active.find((route) => route.id === routeId)?.geometry?.coordinates;
    return ahead[i].flatMap((ride) => {
      if (!ride.position) return [];
      const { at, heading } = onRoad(ride.position, line);
      return [{ id: ride.rideId, ...at, heading, label: `${m.join.onTheWay}. ${nameOf(ride.pickup, language)} – ${nameOf(ride.dropoff, language)}` }];
    });
  });

  // Once it is known where the passenger is and which cars are on their way, the map opens there.
  const ready = height > 0 && me !== undefined && !reading;
  useEffect(() => {
    if (!ready || settled.current) return;
    settled.current = true;
    // Without streets, a map without a stop in it would be empty.
    map.current?.show(viewAround(here ?? nearby[0]?.pickup.location ?? (lowData.on() ? stops[0] : undefined) ?? ADDIS, cars));
  }, [ready, here, nearby, cars, stops]);

  const greeting = { morning: m.home.greetingMorning, afternoon: m.home.greetingAfternoon, evening: m.home.greetingEvening }[greetingPeriod(now)];
  const name = session.status === 'signedIn' ? (session.user.firstName ?? '') : '';

  const choose = (route: Route) => {
    setChosen(route.id);
    if (userId) rideSearchStore.setRouteId(userId, route.id);
  };
  const openRide = (id: string) => router.push({ pathname: '/riding/ride/[id]', params: { id } });
  const results = (from: PlaceRef, to: PlaceRef) => router.push({ pathname: '/riding/results', params: { search: toParam({ ...newSearch(new Date()), from, to, days: 3 }) } });

  // From one saved place to the other; with only one of them, the search asks from where.
  const goTo = (which: keyof SavedPlaces) => {
    const to = kept.places[which];
    const from = kept.places[which === 'home' ? 'work' : 'home'];
    if (!to) setAsking(which);
    else if (from && from.id !== to.id) results(from, to);
    else router.push({ pathname: '/riding/search', params: { search: toParam({ ...newSearch(new Date()), to }) } });
  };
  const savePlace = (place: PlaceRef) => {
    if (userId && asking) rideSearchStore.setPlace(userId, asking, { id: place.id, nameEn: place.nameEn, nameAm: place.nameAm });
    setAsking(null);
    setKept(remembered(userId));
  };
  const known: PlaceRef[] = [...new Map([...kept.recents.flatMap(({ from, to }) => [from, to]), ...active.flatMap((route) => route.locations.map(({ placeId, place }) => ({ id: placeId, nameEn: place.nameEn, nameAm: place.nameAm })))].map((place) => [place.id, place])).values()];

  const showMe = async () => {
    settled.current = true;
    // What is known at once; a fresh position can take seconds.
    if (me) map.current?.show(viewAround(me, cars));
    const found = await locate();
    if (found === 'refused') {
      Alert.alert(m.home.locationOffTitle, m.home.locationOffBody, [
        { text: m.home.notNow, style: 'cancel' },
        { text: m.home.openSettings, onPress: () => void Linking.openSettings() },
      ]);
    } else if (!found) {
      if (!me) Alert.alert(m.home.noPosition);
    } else if (!me || distanceM(me, found) > MOVED_M) {
      map.current?.show(viewAround(found, cars));
    }
  };

  const top = Math.round(height * SHEET_TOP);
  const covered = { top: insets.top + touchTarget + spacing.md, bottom: height - top, left: spacing.lg, right: spacing.lg };

  return (
    <View style={styles.screen} onLayout={({ nativeEvent }) => setHeight(nativeEvent.layout.height)}>
      {height > 0 ? (
        <>
          <CityMap
            ref={map}
            height={height}
            start={viewAround(ADDIS, [])}
            covered={covered}
            stops={stops}
            cars={cars}
            me={me}
            onCar={openRide}
            onMoved={() => {
              settled.current = true;
            }}
          />
          <View style={[styles.floating, { top: insets.top + spacing.xs }]} pointerEvents="box-none">
            <MapButton icon="menu" label={m.home.menu} onPress={() => router.navigate('/account')} />
            <View style={styles.middle} pointerEvents="box-none">
              {pill ? <PeakPill label={pill} /> : null}
            </View>
            <MapButton icon="bell" label={newest.data?.unread ? m.home.messagesNew : m.home.messages} dot={Boolean(newest.data?.unread)} onPress={() => router.navigate('/alerts')} />
          </View>
          <MapSheet
            ref={sheet}
            height={height}
            top={top}
            above={
              <View style={styles.above} pointerEvents="box-none">
                <MapSource map={map} textStyle={styles.source} />
                <MapButton icon="locate" label={m.home.locate} tone={colors.teal} onPress={() => void showMe()} />
              </View>
            }>
            <View style={[styles.padded, styles.hello]}>
              <AppText variant="title" accessibilityRole="header">
                {name ? `${greeting}, ${name}` : greeting}
              </AppText>
              <AppText variant="label" color={colors.gray} style={styles.regular}>
                {m.home.subtitle}
              </AppText>
            </View>

            {session.status === 'signedIn' && session.kept ? (
              <View style={styles.padded}>
                <Notice tone="success" title={m.myData.keptTitle} body={m.myData.keptBody} />
              </View>
            ) : null}
            {kept.unanswered ? (
              <View style={styles.padded}>
                <LinkCard outlined icon="alert" title={kept.asking ? m.join.unknownTitle : m.riding.unansweredTitle} detail={m.riding.unansweredBody} onPress={() => router.push('/riding/confirm')} />
              </View>
            ) : null}

            <View style={styles.padded}>
              <Pressable accessibilityRole="search" accessibilityLabel={m.home.whereTo} onPress={() => router.push('/riding/search')} style={({ pressed }) => [styles.search, pressed && styles.pressed]}>
                <Icon name="search" size={22} color={colors.dark} />
                <AppText variant="field" numberOfLines={1} style={styles.flex}>
                  {m.home.whereTo}
                </AppText>
                <View style={styles.when}>
                  <Icon name="calendar" size={16} color={colors.teal} />
                  <AppText variant="captionStrong">{m.trips.today}</AppText>
                  <Icon name="chevronDown" size={12} color={colors.dark} />
                </View>
              </Pressable>
            </View>

            <View style={[styles.padded, styles.places]}>
              <PlaceBox icon="home" label={m.home.home} place={kept.places.home && nameOf(kept.places.home, language)} onPress={() => goTo('home')} onChange={() => setAsking('home')} />
              <PlaceBox icon="briefcase" label={m.home.work} place={kept.places.work && nameOf(kept.places.work, language)} onPress={() => goTo('work')} onChange={() => setAsking('work')} />
            </View>

            {next ? (
              <View style={[styles.padded, styles.group]}>
                <SectionHead title={m.riding.nextRide} />
                <BookingCard booking={next} now={now} next />
              </View>
            ) : null}

            {nearby.length === 0 && all.length > 0 ? null : (
              <View style={styles.group}>
                <View style={styles.padded}>
                  <SectionHead title={nearby[0] && isNear(nearby[0], here) ? m.home.nearYou : m.home.nextRides} action={nearby.length > 0 ? m.home.seeAll : undefined} onPress={() => sheet.current?.open(allAt.current)} />
                </View>
                {nearby.length > 0 ? (
                  <ScrollView horizontal showsHorizontalScrollIndicator={false} snapToInterval={RIDE_CARD.width + RIDE_CARD.gap} decelerationRate="fast" contentContainerStyle={styles.rail}>
                    {nearby.map((ride) => (
                      <RideCard key={ride.rideId} rail ride={ride} now={now} onPress={() => openRide(ride.rideId)} />
                    ))}
                  </ScrollView>
                ) : (
                  <View style={styles.padded}>
                    {failed ? (
                      <LoadFailed title={m.riding.resultsFailed} error={failed.error} busy={failed.isFetching} onRetry={() => void failed.refetch()} />
                    ) : (
                      <RideCardSpace>{nothing ? <EmptyState icon="car" title={m.riding.noDepartures} body={m.riding.noDeparturesBody} /> : <Loading />}</RideCardSpace>
                    )}
                  </View>
                )}
              </View>
            )}

            {offer ? (
              <View style={[styles.padded, styles.group]}>
                <SectionHead title={m.home.usualRide} />
                <UsualRideCard offer={offer} now={now} />
              </View>
            ) : null}

            {kept.recents.length > 0 ? (
              <View style={styles.padded}>
                <SectionHead title={m.home.recent} />
                {kept.recents.map(({ from, to }) => (
                  <Pressable
                    key={`${from.id} ${to.id}`}
                    accessibilityRole="button"
                    accessibilityLabel={`${nameOf(from, language)} → ${nameOf(to, language)}`}
                    onPress={() => results(from, to)}
                    style={styles.recent}>
                    <Icon name="clock" size={18} color={colors.teal} />
                    <AppText variant="body" numberOfLines={1} style={styles.flex}>
                      {`${nameOf(from, language)} → ${nameOf(to, language)}`}
                    </AppText>
                    <Icon name="chevronRight" size={16} color={colors.gray} />
                  </Pressable>
                ))}
              </View>
            ) : null}

            {all.length > 0 ? (
              <View
                style={styles.group}
                onLayout={({ nativeEvent }) => {
                  allAt.current = nativeEvent.layout.y - spacing.md;
                }}>
                <View style={styles.padded}>
                  <SectionHead title={m.riding.departures} />
                </View>
                {active.length > 1 ? (
                  <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={styles.chips} accessibilityRole="radiogroup">
                    {[...active].sort((a, b) => Number(b.id === lead) - Number(a.id === lead)).map((route) => (
                      <Chip key={route.id} label={nameOf(route, language)} selected={route.id === usual} onPress={() => choose(route)} />
                    ))}
                  </ScrollView>
                ) : active[0] ? (
                  <AppText variant="caption" color={colors.gray} style={styles.padded}>
                    {nameOf(active[0], language)}
                  </AppText>
                ) : null}
                <View style={[styles.padded, styles.group]}>
                  {peak ? <PeakRow peak={peak} now={now} /> : null}
                  {failed ? (
                    <LoadFailed title={m.riding.resultsFailed} error={failed.error} busy={failed.isFetching} onRetry={() => void failed.refetch()} />
                  ) : waiting || timeline?.isPending ? (
                    <Loading />
                  ) : departures.length === 0 ? (
                    <EmptyState icon="car" title={m.riding.noDepartures} body={m.riding.noDeparturesBody} />
                  ) : (
                    <Departures rides={departures} now={now} onOpen={openRide} />
                  )}
                </View>
              </View>
            ) : null}
          </MapSheet>
        </>
      ) : null}
      <NewPolicies hold={!upcoming.bookings || upcoming.bookings.some((booking) => followable(booking, now.getTime()))} />
      {asking ? <PlacePicker title={asking === 'home' ? m.home.homeStop : m.home.workStop} suggestions={known} onSelect={savePlace} onClose={() => setAsking(null)} /> : null}
    </View>
  );
}

function Departures({ rides, now, onOpen }: { rides: TimelineRide[]; now: Date; onOpen: (id: string) => void }) {
  return (
    <Card outlined style={styles.departures}>
      {rides.map((ride, i) => (
        <View key={ride.rideId}>
          {i > 0 ? <Divider /> : null}
          <DepartureRow ride={ride} now={now} onPress={() => onOpen(ride.rideId)} />
        </View>
      ))}
    </Card>
  );
}

function remembered(userId: string | null) {
  if (!userId) return { recents: [], places: {} as SavedPlaces, unanswered: false };
  const attempt = rideSearchStore.attempt(userId);
  return {
    recents: rideSearchStore.recents(userId),
    routeId: rideSearchStore.routeId(userId),
    places: rideSearchStore.places(userId),
    unanswered: attempt !== null,
    asking: attempt?.asking,
  };
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.bg, overflow: 'hidden' },
  flex: { flex: 1 },
  floating: { position: 'absolute', left: spacing.xl, right: spacing.xl, flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  middle: { flex: 1, alignItems: 'center' },
  above: { flexDirection: 'row', alignItems: 'flex-end', justifyContent: 'space-between', paddingHorizontal: spacing.xl },
  source: { fontSize: 10, textShadowColor: colors.white, textShadowRadius: 3 },
  padded: { paddingHorizontal: spacing.xl },
  hello: { gap: spacing.xxs },
  regular: { fontWeight: '400' },
  search: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, height: 56, paddingLeft: spacing.lg, paddingRight: spacing.md, borderRadius: 14, backgroundColor: colors.bg },
  when: { height: 32, flexDirection: 'row', alignItems: 'center', gap: 6, paddingHorizontal: spacing.md, borderRadius: radius.pill, backgroundColor: colors.white },
  pressed: { opacity: 0.85 },
  places: { flexDirection: 'row', gap: 10 },
  group: { gap: spacing.md },
  rail: { gap: RIDE_CARD.gap, paddingHorizontal: spacing.xl },
  recent: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget },
  chips: { gap: spacing.sm, paddingHorizontal: spacing.xl },
  departures: { paddingVertical: spacing.xs },
});
