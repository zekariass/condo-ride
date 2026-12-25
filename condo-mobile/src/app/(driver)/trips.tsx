import { useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import { usePastRides, useSchedules, useUpcomingRides } from '@/api/rides';
import { Loading, Notice } from '@/components/driver/parts';
import { LinkCard, LoadFailed } from '@/components/trips/parts';
import { TripsByDay } from '@/components/trips/ride-cards';
import { Button, Chip, EmptyState, Screen } from '@/components/ui';
import { listOf } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useNow, usePull } from '@/trips/hooks';

/** D13 The driver's trips, upcoming and past, and the way to the repeating ones (Figma 72:2749). */
export default function DriverTrips() {
  const { m, language } = useI18n();
  const router = useRouter();
  const { canPublish } = useSession();
  const now = useNow();
  const dev = useDevParams();
  const [scope, setScope] = useState<'upcoming' | 'past'>(dev.open === 'past' ? 'past' : 'upcoming');
  const upcoming = useUpcomingRides();
  const past = usePastRides(scope === 'past');
  const schedules = useSchedules();
  useFresh(upcoming.refetch);
  useFresh(schedules.refetch);

  const query = scope === 'upcoming' ? upcoming : past;
  const rides = scope === 'upcoming' ? upcoming.data : past.data?.pages.flatMap((page) => page.items);
  const pull = usePull(() => Promise.all([query.refetch(), schedules.refetch()]));

  const count = (status: 'ACTIVE' | 'PAUSED') => schedules.data?.filter((schedule) => schedule.status === status).length ?? 0;
  const counts = [
    count('ACTIVE') ? interpolate(m.trips.schedulesActive, { count: count('ACTIVE') }) : null,
    count('PAUSED') ? interpolate(m.trips.schedulesPaused, { count: count('PAUSED') }) : null,
  ].filter((text) => text !== null);

  return (
    <Screen title={m.driver.tripsTitle} refreshControl={<RefreshControl {...pull} />}>
      <View style={styles.chips} accessibilityRole="radiogroup">
        <Chip label={m.trips.upcoming} selected={scope === 'upcoming'} onPress={() => setScope('upcoming')} />
        <Chip label={m.trips.past} selected={scope === 'past'} onPress={() => setScope('past')} />
      </View>
      {scope === 'upcoming' ? (
        <LinkCard
          icon="repeat"
          title={m.trips.schedules}
          detail={schedules.data ? (counts.length > 0 ? listOf(counts, language) : m.trips.schedulesNone) : undefined}
          onPress={() => router.push('/driving/schedules')}
        />
      ) : null}

      {rides ? (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {rides.length > 0 ? (
            <TripsByDay rides={rides} now={now} />
          ) : (
            <EmptyState icon="calendar" title={m.trips.noneTitle} body={scope === 'past' ? m.trips.nonePast : m.trips.noneBody} />
          )}
        </>
      ) : query.isError ? (
        <LoadFailed title={m.trips.loadFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
      {scope === 'past' && past.hasNextPage ? (
        <Button variant="soft" label={m.trips.more} loading={past.isFetchingNextPage} onPress={() => void past.fetchNextPage()} />
      ) : null}
      {scope === 'upcoming' && canPublish ? (
        <Button variant="secondary" icon="plus" label={m.trips.publish} onPress={() => router.push('/driving/publish')} />
      ) : null}
    </Screen>
  );
}

const styles = StyleSheet.create({ chips: { flexDirection: 'row', gap: spacing.sm } });
