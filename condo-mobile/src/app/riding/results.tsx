import { useState } from 'react';
import { Pressable, RefreshControl, ScrollView, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import type { SearchEmptyAction } from '@/api/alert-types';
import type { RideResult, SearchTab } from '@/api/booking-types';
import { useRideSearch } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { AlertOffer } from '@/components/alerts/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { RideCard } from '@/components/riding/parts';
import { LoadFailed } from '@/components/trips/parts';
import { AppText, Button, Card, Chip, EmptyState } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { fromParam, toParam } from '@/riding/params';
import { criteriaOf, TABS, widened, type RideSearch } from '@/riding/search';
import { searchText } from '@/riding/texts';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useNow, usePull } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

/**
 * P05 Rides found (Figma 16:123, 77:184, 77:231, 77:270, 87:2, 87:116). "All" is the smart search, the other tabs
 * browse. `alert`: the search came from a route alert, so none is offered.
 */
export default function Results() {
  const { search, alert } = useLocalSearchParams<{ search?: string; alert?: string }>();
  const dev = useDevParams();
  return <Found key={`${search ?? ''}${dev.link ?? ''}`} initial={search} hasAlert={!!alert} />;
}

function Found({ initial, hasAlert }: { initial?: string; hasAlert: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const dev = useDevParams();
  // The window starts now, so it is worked out once per search and not at every render.
  const [{ search, criteria }, setAsked] = useState(() => asked(fromParam(initial, new Date())));
  const [tab, setTab] = useState<SearchTab | undefined>(TABS.find((name) => name === dev.open));
  const query = useRideSearch(criteria, tab ?? 'SMART');
  const pull = usePull(query.refetch);

  const pages = query.data?.pages ?? [];
  const rides = pages.flatMap((page) => page.items.map((ride) => ({ ride, searchId: page.searchId })));
  const change = () => router.dismissTo({ pathname: '/riding/search', params: { search: toParam(search) } });
  const widen = (wider: RideSearch) => {
    setTab(undefined);
    setAsked(asked(wider));
  };
  const open = (ride: RideResult, searchId: string) =>
    router.push({
      pathname: '/riding/ride/[id]',
      params: { id: ride.rideId, pickup: ride.pickup.placeId, dropoff: ride.dropoff.placeId, seats: String(search.seats), searchId },
    });

  // An alert is for two places; both ends are, however the search was made.
  const alertable = !hasAlert && !!search.from && !!search.to;
  const createAlert = () => router.push({ pathname: '/riding/alert', params: { search: toParam(search) } });

  const tabName: Partial<Record<SearchTab, string>> = { ON_THE_WAY: m.join.onTheWay, DEPARTING_SOON: m.riding.tabSoon, SCHEDULED: m.riding.tabScheduled, NEW: m.riding.tabNew };
  const widenLabel = (action: SearchEmptyAction, wider: RideSearch) =>
    action === 'INCREASE_WALK'
      ? interpolate(m.riding.walkUpTo, { distance: interpolate(m.riding.km, { count: wider.walkMeters / 1000 }) })
      : wider.days === 1
        ? m.riding.wholeDay
        : interpolate(m.riding.searchDays, { count: wider.days });

  return (
    <StepScreen title={m.riding.resultsTitle} refreshControl={<RefreshControl {...pull} />}>
      <Pressable accessibilityRole="button" accessibilityHint={m.trips.change} onPress={change}>
        <Card style={styles.head}>
          <View style={styles.flex}>
            <AppText variant="bodyStrong">{search.from && search.to ? `${nameOf(search.from, language)} → ${nameOf(search.to, language)}` : m.riding.chooseFrom}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {searchText(search, now, m, i18n)}
            </AppText>
          </View>
          <AppText variant="captionStrong" color={colors.teal}>
            {m.trips.change}
          </AppText>
        </Card>
      </Pressable>
      <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.bleed} contentContainerStyle={styles.chips} accessibilityRole="radiogroup">
        <Chip label={m.riding.tabAll} selected={!tab} onPress={() => setTab(undefined)} />
        {TABS.map((name) => (
          <Chip key={name} label={tabName[name] ?? name} selected={tab === name} onPress={() => setTab(name)} />
        ))}
      </ScrollView>

      {!criteria ? (
        <>
          <EmptyState icon="clock" title={m.riding.noneTitle} body={m.trips.timePassed} />
          <Button variant="secondary" label={m.trips.change} onPress={change} />
        </>
      ) : rides.length > 0 ? (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {rides.map(({ ride, searchId }) => (
            <RideCard key={ride.rideId} ride={ride} now={now} anyTime={!search.time || !!search.until} onPress={() => open(ride, searchId)} />
          ))}
          {query.hasNextPage ? <Button variant="soft" label={m.trips.more} loading={query.isFetchingNextPage} onPress={() => void query.fetchNextPage()} /> : null}
          {alertable ? <AlertOffer onPress={createAlert} /> : null}
        </>
      ) : query.isError ? (
        <LoadFailed title={m.riding.resultsFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : query.isPending ? (
        <Loading />
      ) : (
        <Nothing tab={tab} onAll={() => setTab(undefined)} onAlert={alertable ? createAlert : undefined}>
          {(pages[0]?.emptyState?.actions ?? []).filter((action) => action !== 'CREATE_ROUTE_ALERT').map((action, i) => {
            const wider = widened(search, action);
            return wider ? <Button key={action} variant={i === 0 && !alertable ? 'secondary' : 'soft'} label={widenLabel(action, wider)} onPress={() => widen(wider)} /> : null;
          })}
        </Nothing>
      )}
    </StepScreen>
  );
}

function asked(search: RideSearch) {
  return { search, criteria: criteriaOf(search, new Date()) };
}

/** In a tab the first thing to try is all rides. Otherwise it is to be told when there is one, then a wider search. */
function Nothing({ tab, onAll, onAlert, children }: { tab?: SearchTab; onAll: () => void; onAlert?: () => void; children: React.ReactNode }) {
  const { m } = useI18n();
  if (tab) {
    return (
      <>
        <EmptyState icon="car" title={m.riding.noneTabTitle} body={m.riding.noneTabBody} />
        <Button variant="secondary" label={m.riding.seeAll} onPress={onAll} />
        {onAlert ? <Button variant="soft" label={m.alerts.tellMe} onPress={onAlert} /> : null}
      </>
    );
  }
  return (
    <>
      <EmptyState icon="car" title={m.riding.noneTitle} body={onAlert ? m.alerts.noRidesBody : m.riding.noneBody} />
      {onAlert ? <Button variant="secondary" label={m.alerts.tellMe} onPress={onAlert} /> : null}
      {children}
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  head: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingVertical: spacing.md },
  bleed: { marginHorizontal: -spacing.xl, flexGrow: 0 },
  chips: { gap: spacing.sm, paddingHorizontal: spacing.xl },
});
