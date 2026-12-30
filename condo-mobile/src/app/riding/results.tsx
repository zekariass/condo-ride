import { useEffect, useRef, useState } from 'react';
import { Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import type { SearchEmptyAction } from '@/api/alert-types';
import type { RideResult, SearchSort, SearchTab } from '@/api/booking-types';
import { useRideSearch } from '@/api/bookings';
import { useRoutes } from '@/api/rides';
import { AlertOffer } from '@/components/alerts/parts';
import { Loading, Notice } from '@/components/driver/parts';
import { useLeave } from '@/components/driver/step-screen';
import { CityMap, type CityMapRef, type MapCar } from '@/components/map/city-map';
import { MapSheet } from '@/components/map/map-sheet';
import { MapButton } from '@/components/riding/home-parts';
import { RideCard } from '@/components/riding/ride-card';
import { LoadFailed, Sheet } from '@/components/trips/parts';
import { AppText, Button, Chip, Icon } from '@/components/ui';
import type { Messages } from '@/i18n/en';
import { interpolate, useI18n } from '@/i18n/i18n';
import { ADDIS, boxAround, distanceM, onRoad } from '@/map/geo';
import { useMyPlace } from '@/map/my-place';
import { fromParam, toParam } from '@/riding/params';
import { pillOf } from '@/riding/pills';
import { wayOf } from '@/riding/results-map';
import { criteriaOf, SORTS, TABS, widened, type RideSearch } from '@/riding/search';
import { conditionTitle, searchText, walkLine, walkMinutes, windowLine, worthWalking } from '@/riding/texts';
import { colors, radius, shadow, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useInFront, useNow } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

/** Where the sheet begins, as a part of the screen (Figma P05: 404 of 844). */
const SHEET_TOP = 0.479;
/** Shown with the way when they are this close to its start; others are found by moving the map. */
const CAR_NEAR_M = 4_000;
const ME_NEAR_M = 1_500;
/** Without a way to show, for example offline: the city. */
const CITY = boxAround([
  { lat: ADDIS.lat - 0.05, lng: ADDIS.lng - 0.08 },
  { lat: ADDIS.lat + 0.05, lng: ADDIS.lng + 0.08 },
]);

/**
 * P05 Rides found (Figma 16:123, states 126:2 and 126:290): the way on the map with the cars that can be joined, and the
 * rides in a sheet, in the order the passenger chooses. The map shows the way of the first ride, the framed one.
 * `alert`: the search came from a route alert, so none is offered.
 */
export default function Results() {
  const { search, alert } = useLocalSearchParams<{ search?: string; alert?: string }>();
  const dev = useDevParams();
  return <Found key={`${search ?? ''}${dev.link ?? ''}`} initial={search} hasAlert={!!alert} />;
}

const sortName = (sort: SearchSort, m: Messages) =>
  ({ EARLIEST: m.riding.sortEarliest, CHEAPEST: m.riding.sortCheapest, TOP_RATED: m.riding.sortRated, MOST_SEATS: m.riding.sortSeats, BEST_MATCH: m.riding.sortBest })[sort];

/** "All" is the smart search, the others browse. */
function tabText(tab: SearchTab | undefined, m: Messages): { title: string; detail: string } {
  switch (tab) {
    case 'ON_THE_WAY':
      return { title: m.riding.tabWay, detail: m.riding.tabWayBody };
    case 'DEPARTING_SOON':
      return { title: m.riding.tabSoon, detail: m.riding.tabSoonBody };
    case 'SCHEDULED':
      return { title: m.riding.tabScheduled, detail: m.riding.tabScheduledBody };
    case 'NEW':
      return { title: m.riding.tabNew, detail: m.riding.tabNewBody };
    default:
      return { title: m.riding.tabAll, detail: m.riding.tabAllBody };
  }
}

function Found({ initial, hasAlert }: { initial?: string; hasAlert: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const insets = useSafeAreaInsets();
  const router = useRouter();
  const leave = useLeave();
  const now = useNow();
  const inFront = useInFront();
  const dev = useDevParams();
  const { me } = useMyPlace();
  const routes = useRoutes();
  const [height, setHeight] = useState(0);
  // The window starts now, so it is worked out once per search and not at every render.
  const [{ search, criteria }, setAsked] = useState(() => asked(fromParam(initial, new Date())));
  const [tab, setTab] = useState<SearchTab | undefined>(TABS.find((name) => name === dev.open));
  const [sort, setSort] = useState<SearchSort>(SORTS.find((name) => name === dev.open) ?? SORTS[0]);
  const [choosing, setChoosing] = useState(dev.open === 'which');
  const map = useRef<CityMapRef>(null);
  const shownFor = useRef<string>(undefined);
  const query = useRideSearch(criteria, tab ?? 'SMART', sort, inFront);

  const pages = query.data?.pages ?? [];
  // Read again, a ride can come on two pages.
  const rides = [...new Map(pages.flatMap((page) => page.items.map((ride) => [ride.rideId, { ride, searchId: page.searchId }] as const))).values()];
  const change = () => router.dismissTo({ pathname: '/riding/search', params: { search: toParam(search) } });
  const widen = (wider: RideSearch) => {
    setTab(undefined);
    setAsked(asked(wider));
  };
  const open = (ride: RideResult, searchId: string) =>
    router.push({
      pathname: '/riding/ride/[id]',
      params: { id: ride.rideId, pickup: ride.pickup.placeId, dropoff: ride.dropoff.placeId, seats: String(search.seats), searchId, ...(search.weekdays ? { weekdays: '1' } : {}) },
    });

  // An alert is for two places; both ends are, however the search was made.
  const alertable = !hasAlert && !!search.from && !!search.to;
  const createAlert = () => router.push({ pathname: '/riding/alert', params: { search: toParam(search) } });
  const widenLabel = (action: SearchEmptyAction, wider: RideSearch) =>
    action === 'INCREASE_WALK'
      ? interpolate(m.riding.walkUpTo, { distance: interpolate(m.riding.km, { count: wider.walkMeters / 1000 }) })
      : wider.days === 1
        ? m.riding.wholeDay
        : interpolate(m.riding.searchDays, { count: wider.days });

  // ---- the map
  const first = rides[0]?.ride;
  const way = wayOf(routes.data ?? [], search, first);
  const detail = (metres: number | null | undefined, plain: string, walk: string) => (worthWalking(metres) ? interpolate(walk, { minutes: walkMinutes(metres) }) : plain);
  const shownWay = way && {
    line: way.line,
    from: { ...way.from.location, name: nameOf(way.from, language), detail: detail(first?.pickup.walkMeters, m.riding.pickup, m.riding.pickupWalk) },
    to: { ...way.to.location, name: nameOf(way.to, language), detail: detail(first?.dropoff.walkMeters, m.riding.dropoff, m.riding.dropoffWalk) },
  };
  const cars: MapCar[] = rides.flatMap(({ ride }) => {
    if (!ride.position) return [];
    const { at, heading } = onRoad(ride.position, routes.data?.find((route) => route.id === ride.route.id)?.geometry?.coordinates);
    return [{ id: ride.rideId, ...at, heading, label: `${m.join.onTheWay}. ${ride.driver.firstName}. ${nameOf(ride.pickup, language)} – ${nameOf(ride.dropoff, language)}` }];
  });
  const here = me && way && distanceM(me, way.from.location) < ME_NEAR_M ? me : null;
  const box = way
    ? boxAround([...way.line.map(([lng, lat]) => ({ lat, lng })), ...cars.filter((car) => distanceM(car, way.from.location) < CAR_NEAR_M), ...(here ? [here] : [])])
    : CITY;
  // Moves only for another way: what the passenger did with the map stays.
  const wayKey = way && height > 0 ? [way.routeId, way.from.placeId, way.to.placeId, here ? 'me' : ''].join(' ') : undefined;
  useEffect(() => {
    if (!wayKey || shownFor.current === wayKey) return;
    shownFor.current = wayKey;
    map.current?.show(box);
  }, [wayKey, box]);

  const top = Math.round(height * SHEET_TOP);
  const covered = { top: insets.top + HEAD + spacing.xxxl, bottom: height - top + spacing.xxl, left: spacing.xxxl, right: spacing.xxxl };

  const count = pages[pages.length - 1]?.rideCount ?? 0;
  const none = !!criteria && !query.isPending && !query.isError && rides.length === 0;
  const title = !criteria || none ? (tab && criteria ? m.riding.noneTabTitle : m.riding.noneTitle) : rides.length > 0 ? (count === 1 ? m.riding.foundOne : interpolate(m.riding.found, { count })) : query.isPending ? m.riding.looking : m.riding.resultsTitle;
  const names = search.from && search.to ? `${nameOf(search.from, language)} → ${nameOf(search.to, language)}` : m.riding.chooseFrom;
  const when = windowLine(search, criteria?.window, now, m, i18n);

  return (
    <View style={styles.screen} onLayout={({ nativeEvent }) => setHeight(nativeEvent.layout.height)}>
      {height > 0 ? (
        <>
          <CityMap
            ref={map}
            height={height}
            start={box}
            covered={covered}
            stops={(way?.between ?? []).map((stop) => ({ id: stop.placeId, name: '', ...stop.location }))}
            way={shownWay ?? undefined}
            cars={cars}
            me={me}
            onCar={(id) => {
              const found = rides.find(({ ride }) => ride.rideId === id);
              if (found) open(found.ride, found.searchId);
            }}
          />
          <View style={[styles.floating, { top: insets.top + spacing.xs }]} pointerEvents="box-none">
            <MapButton icon="back" label={m.drive.back} onPress={leave} />
            <View style={styles.summary}>
              <Pressable accessibilityRole="button" accessibilityHint={m.trips.change} onPress={change} style={({ pressed }) => [styles.asked, pressed && styles.pressed]}>
                <AppText variant="labelStrong" numberOfLines={1}>
                  {names}
                </AppText>
                <AppText variant="small" color={colors.gray} numberOfLines={1}>
                  {searchText(search, now, m, i18n)}
                </AppText>
              </Pressable>
              <Pressable accessibilityRole="button" accessibilityLabel={`${m.riding.which}. ${tabText(tab, m).title}`} hitSlop={8} onPress={() => setChoosing(true)} style={({ pressed }) => [styles.which, pressed && styles.pressed]}>
                <Icon name="sliders" size={20} color={tab ? colors.teal : colors.dark} />
                {tab ? <View style={styles.dot} /> : null}
              </Pressable>
            </View>
          </View>
          <MapSheet
            height={height}
            top={top}
            above={
              <Pressable accessibilityRole="button" accessibilityLabel={m.home.mapSource} accessibilityHint={m.home.mapSourceHint} hitSlop={12} onPress={() => map.current?.about()} style={styles.source}>
                <AppText variant="micro" color={colors.gray}>
                  {m.home.mapSource}
                </AppText>
              </Pressable>
            }>
            <View style={[styles.padded, styles.title]}>
              <AppText variant="figure" accessibilityRole="header" accessibilityLiveRegion="polite">
                {title}
              </AppText>
              <AppText variant="small" color={colors.gray}>
                {tab ? `${tabText(tab, m).title} · ${when}` : when}
              </AppText>
            </View>

            {rides.length > 0 ? (
              <>
                <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={styles.chips} accessibilityRole="radiogroup" accessibilityLabel={m.riding.sort}>
                  {SORTS.map((name) => (
                    <Chip key={name} label={sortName(name, m)} selected={sort === name} onPress={() => setSort(name)} />
                  ))}
                </ScrollView>
                <View style={[styles.padded, styles.list, query.isPlaceholderData && styles.old, { paddingBottom: insets.bottom }]}>
                  {query.isError ? (
                    <>
                      <Notice tone="warning" icon="wifiOff" body={m.common.offline} />
                      <Button variant="soft" label={m.common.retry} loading={query.isFetching} onPress={() => void query.refetch()} />
                    </>
                  ) : null}
                  {rides.map(({ ride, searchId }, i) => (
                    <RideCard
                      key={ride.rideId}
                      ride={ride}
                      now={now}
                      marked={i === 0}
                      pill={pillOf(ride, m, language, !search.time || !!search.until)}
                      walk={walkLine(ride, m)}
                      condition={ride.conditionalDeparture ? conditionTitle(ride.conditionalDeparture, m) : undefined}
                      onPress={() => open(ride, searchId)}
                    />
                  ))}
                  {query.hasNextPage ? <Button variant="soft" label={m.trips.more} loading={query.isFetchingNextPage} onPress={() => void query.fetchNextPage()} /> : null}
                  {alertable ? <AlertOffer onPress={createAlert} /> : null}
                </View>
              </>
            ) : (
              <View style={[styles.padded, styles.list, { paddingBottom: insets.bottom }]}>
                {!criteria ? (
                  <>
                    <AppText variant="body" color={colors.gray}>
                      {m.trips.timePassed}
                    </AppText>
                    <Button label={m.trips.change} onPress={change} />
                  </>
                ) : query.isError ? (
                  <LoadFailed title={m.riding.resultsFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
                ) : query.isPending ? (
                  <Loading />
                ) : (
                  <Nothing tab={tab} onAll={() => setTab(undefined)} onAlert={alertable ? createAlert : undefined}>
                    {(pages[0]?.emptyState?.actions ?? []).filter((action) => action !== 'CREATE_ROUTE_ALERT').map((action) => {
                      const wider = widened(search, action);
                      return wider ? <Button key={action} variant="soft" label={widenLabel(action, wider)} onPress={() => widen(wider)} /> : null;
                    })}
                  </Nothing>
                )}
              </View>
            )}
          </MapSheet>
        </>
      ) : null}
      {choosing ? (
        <Sheet
          title={m.riding.which}
          onClose={() => setChoosing(false)}
          footer={
            <Button
              variant="soft"
              label={m.riding.changeSearch}
              onPress={() => {
                setChoosing(false);
                change();
              }}
            />
          }>
          <View accessibilityRole="radiogroup" style={styles.options}>
            {[undefined, ...TABS].map((name) => (
              <Which
                key={name ?? 'ALL'}
                {...tabText(name, m)}
                selected={tab === name}
                onPress={() => {
                  setTab(name);
                  setChoosing(false);
                }}
              />
            ))}
          </View>
        </Sheet>
      ) : null}
    </View>
  );
}

function asked(search: RideSearch) {
  return { search, criteria: criteriaOf(search, new Date()) };
}

/** A row of "Which rides" (Figma 126:2). */
function Which({ title, detail, selected, onPress }: { title: string; detail: string; selected: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="radio" accessibilityState={{ selected }} accessibilityLabel={`${title}. ${detail}`} onPress={onPress} style={({ pressed }) => [styles.option, pressed && styles.pressed]}>
      <View style={styles.optionText}>
        <AppText variant="labelStrong">{title}</AppText>
        <AppText variant="small" color={colors.gray}>
          {detail}
        </AppText>
      </View>
      <View style={[styles.radio, selected && styles.radioOn]} />
    </Pressable>
  );
}

/** In a tab the first thing to try is all rides. Otherwise it is to be told when there is one, then a wider search. */
function Nothing({ tab, onAll, onAlert, children }: { tab?: SearchTab; onAll: () => void; onAlert?: () => void; children: React.ReactNode }) {
  const { m } = useI18n();
  return (
    <>
      <View style={styles.none}>
        {onAlert && !tab ? <AppText variant="labelStrong">{m.riding.tellTitle}</AppText> : null}
        <AppText variant="small" color={colors.gray}>
          {tab ? m.riding.noneTabBody : onAlert ? m.riding.tellBody : m.riding.noneBody}
        </AppText>
      </View>
      {tab ? <Button variant="secondary" label={m.riding.seeAll} onPress={onAll} /> : null}
      {onAlert ? <Button variant={tab ? 'soft' : 'secondary'} label={m.riding.tellMe} onPress={onAlert} /> : null}
      {tab ? null : children}
    </>
  );
}

const HEAD = 51;

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.bg },
  pressed: { opacity: 0.6 },
  floating: { position: 'absolute', left: spacing.xl, right: spacing.xl, flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  summary: { flex: 1, minHeight: HEAD, flexDirection: 'row', alignItems: 'center', borderRadius: 22, backgroundColor: colors.white, ...shadow.float },
  asked: { flex: 1, minHeight: HEAD, justifyContent: 'center', paddingLeft: spacing.lg, paddingVertical: spacing.sm },
  which: { width: 52, height: HEAD, alignItems: 'center', justifyContent: 'center' },
  dot: { position: 'absolute', top: 13, right: 12, width: 8, height: 8, borderRadius: 4, borderWidth: 1.5, borderColor: colors.white, backgroundColor: colors.teal },
  source: { alignSelf: 'flex-start', marginLeft: spacing.xl },
  padded: { paddingHorizontal: spacing.xl },
  title: { gap: spacing.xxs },
  chips: { gap: spacing.sm, paddingHorizontal: spacing.xl },
  list: { gap: spacing.md + spacing.xxs },
  old: { opacity: 0.5 },
  options: { marginTop: -spacing.sm },
  option: { minHeight: 57, flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingVertical: 10, borderBottomWidth: 1, borderBottomColor: colors.line },
  optionText: { flex: 1, gap: spacing.xxs },
  radio: { width: 20, height: 20, borderRadius: 10, borderWidth: 1.5, borderColor: colors.line, backgroundColor: colors.white },
  radioOn: { borderWidth: 6, borderColor: colors.teal },
  none: { gap: spacing.xs + spacing.xxs, padding: spacing.lg, borderRadius: radius.lg, backgroundColor: colors.tealBg },
});
