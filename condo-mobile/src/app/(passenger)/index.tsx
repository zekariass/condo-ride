import { useCallback, useState } from 'react';
import { Pressable, RefreshControl, ScrollView, StyleSheet, View } from 'react-native';
import { useFocusEffect, useRouter } from 'expo-router';
import { SafeAreaView } from 'react-native-safe-area-context';

import type { Route } from '@/api/ride-types';
import { bookingKeys, usePeak, useTimelines, useUpcomingBookings, useUserId, useUsualRide } from '@/api/bookings';
import { queryClient } from '@/api/queries';
import { useRoutes } from '@/api/rides';
import { Loading, Notice } from '@/components/driver/parts';
import { BookingCard, DepartureRow } from '@/components/riding/parts';
import { PeakRow, UsualRideCard } from '@/components/riding/usual-ride';
import { Divider, LinkCard, LoadFailed } from '@/components/trips/parts';
import { AppText, Card, Chip, EmptyState, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { greetingPeriod } from '@/lib/format';
import { departuresAhead, routeToOpen } from '@/riding/home-route';
import { toParam } from '@/riding/params';
import { newSearch } from '@/riding/search';
import { useSession } from '@/session/session';
import { rideSearchStore } from '@/storage/ride-search';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

const DEPARTURES = 6;
const LATE_MS = 3 * 3_600_000;
const rereadTimelines = () => queryClient.invalidateQueries({ queryKey: bookingKeys.timelines });

/**
 * P03 Home (Figma 15:4, 77:50, 94:2): where to, the next ride booked, the usual one to book again and what leaves soon on
 * the passenger's usual route, with its peak hours. Rides already on their way are in the same list, marked. The live map waits for a map library (W-9).
 */
export default function Home() {
  const { m, language } = useI18n();
  const { session } = useSession();
  const router = useRouter();
  const userId = useUserId();
  const now = useNow();
  const upcoming = useUpcomingBookings();
  const routes = useRoutes();
  const [chosen, setChosen] = useState<string>();
  // What the phone remembers changes on other screens.
  const [kept, setKept] = useState(() => remembered(userId));
  useFocusEffect(useCallback(() => setKept(remembered(userId)), [userId]));

  // A late ride stays here until it has ended; the phone's own copy cannot know that for ever.
  const next = upcoming.bookings?.find((booking) => Date.parse(booking.dropoff.at) + LATE_MS > now.getTime());
  const active = (routes.data ?? []).filter((route) => route.status === 'ACTIVE' && route.locations.length > 1);
  const order = [...new Set([kept.routeId, next?.ride.route.id, ...active.map((route) => route.id)])].filter((id): id is string => active.some((route) => route.id === id));
  const timelines = useTimelines(order);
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
  const again = useUsualRide();
  const offer = again.data?.offer && Date.parse(again.data.offer.ride.pickup.at) > now.getTime() ? again.data.offer : null;
  useFresh(upcoming.query.refetch);
  useFresh(again.refetch);
  // Positions and seats change: read again when the screen comes back to the front.
  useFresh(rereadTimelines);
  const pull = usePull(() => Promise.all([upcoming.query.refetch(), again.refetch(), routes.refetch(), rereadTimelines()]));

  const greeting = { morning: m.home.greetingMorning, afternoon: m.home.greetingAfternoon, evening: m.home.greetingEvening }[greetingPeriod(now)];
  const name = session.status === 'signedIn' ? (session.user.firstName ?? '') : '';

  const choose = (route: Route) => {
    setChosen(route.id);
    if (userId) rideSearchStore.setRouteId(userId, route.id);
  };
  const failed = routes.isError && !routes.data ? routes : timeline?.isError && !timeline.data ? timeline : null;

  return (
    <SafeAreaView edges={['top']} style={styles.safe}>
      <ScrollView contentContainerStyle={styles.content} refreshControl={<RefreshControl {...pull} />}>
        <View style={styles.hello}>
          <AppText variant="title" accessibilityRole="header">
            {name ? `${greeting}, ${name}` : greeting}
          </AppText>
          <AppText variant="body" color={colors.gray}>
            {m.home.subtitle}
          </AppText>
        </View>

        {session.status === 'signedIn' && session.kept ? <Notice tone="success" title={m.myData.keptTitle} body={m.myData.keptBody} /> : null}

        {kept.unanswered ? <LinkCard icon="alert" title={kept.asking ? m.join.unknownTitle : m.riding.unansweredTitle} detail={m.riding.unansweredBody} onPress={() => router.push('/riding/confirm')} /> : null}

        <View>
          <Pressable accessibilityRole="search" accessibilityLabel={m.home.whereTo} onPress={() => router.push('/riding/search')} style={({ pressed }) => [styles.search, pressed && styles.pressed]}>
            <Icon name="search" />
            <AppText variant="heading" style={styles.flex}>
              {m.home.whereTo}
            </AppText>
          </Pressable>
          {kept.recents.map(({ from, to }) => (
            <Pressable
              key={`${from.id} ${to.id}`}
              accessibilityRole="button"
              accessibilityLabel={`${nameOf(from, language)} → ${nameOf(to, language)}`}
              onPress={() => router.push({ pathname: '/riding/results', params: { search: toParam({ ...newSearch(new Date()), from, to, days: 3 }) } })}
              style={styles.recent}>
              <Icon name="clock" size={18} color={colors.teal} />
              <AppText variant="body" numberOfLines={1} style={styles.flex}>
                {`${nameOf(from, language)} → ${nameOf(to, language)}`}
              </AppText>
              <Icon name="chevronRight" size={16} color={colors.gray} />
            </Pressable>
          ))}
        </View>

        {next ? (
          <View style={styles.group}>
            <AppText variant="heading">{m.riding.nextRide}</AppText>
            <BookingCard booking={next} now={now} next />
          </View>
        ) : null}

        {offer ? (
          <View style={styles.group}>
            <AppText variant="heading">{m.home.usualRide}</AppText>
            <UsualRideCard offer={offer} now={now} />
          </View>
        ) : null}

        <View style={styles.group}>
          <AppText variant="heading">{m.riding.departures}</AppText>
          {active.length > 1 ? (
            <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.bleed} contentContainerStyle={styles.chips} accessibilityRole="radiogroup">
              {[...active].sort((a, b) => Number(b.id === lead) - Number(a.id === lead)).map((route) => (
                <Chip key={route.id} label={nameOf(route, language)} selected={route.id === usual} onPress={() => choose(route)} />
              ))}
            </ScrollView>
          ) : active[0] ? (
            <AppText variant="caption" color={colors.gray}>
              {nameOf(active[0], language)}
            </AppText>
          ) : null}
          {peak ? <PeakRow peak={peak} now={now} /> : null}
          {failed ? (
            <LoadFailed title={m.riding.resultsFailed} error={failed.error} busy={failed.isFetching} onRetry={() => void failed.refetch()} />
          ) : routes.isPending || waiting || timeline?.isPending ? (
            <Loading />
          ) : departures.length === 0 ? (
            <Card>
              <EmptyState icon="car" title={m.riding.noDepartures} body={m.riding.noDeparturesBody} />
            </Card>
          ) : (
            <Card style={styles.departures}>
              {departures.map((ride, i) => (
                <View key={ride.rideId}>
                  {i > 0 ? <Divider /> : null}
                  <DepartureRow ride={ride} now={now} onPress={() => router.push({ pathname: '/riding/ride/[id]', params: { id: ride.rideId } })} />
                </View>
              ))}
            </Card>
          )}
        </View>
      </ScrollView>
    </SafeAreaView>
  );
}

function remembered(userId: string | null) {
  if (!userId) return { recents: [], unanswered: false };
  const attempt = rideSearchStore.attempt(userId);
  return { recents: rideSearchStore.recents(userId), routeId: rideSearchStore.routeId(userId), unanswered: attempt !== null, asking: attempt?.asking };
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.bg },
  flex: { flex: 1 },
  content: { padding: spacing.xl, gap: spacing.xl },
  hello: { gap: spacing.xs },
  search: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.md,
    backgroundColor: colors.white,
    borderWidth: 1,
    borderColor: colors.line,
    borderRadius: radius.md,
    paddingHorizontal: spacing.lg,
    minHeight: 56,
  },
  pressed: { opacity: 0.85 },
  recent: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget, paddingHorizontal: spacing.lg },
  group: { gap: spacing.md },
  bleed: { marginHorizontal: -spacing.xl, flexGrow: 0 },
  chips: { gap: spacing.sm, paddingHorizontal: spacing.xl },
  departures: { paddingVertical: spacing.xs },
});
