import { RefreshControl } from 'react-native';
import { useRouter } from 'expo-router';

import { useUpcomingRides } from '@/api/rides';
import { Notice, Loading } from '@/components/driver/parts';
import { PublishNotice } from '@/components/driver/entry';
import { LoadFailed } from '@/components/trips/parts';
import { NextTripCard, TripsByDay } from '@/components/trips/ride-cards';
import { AppText, Button, EmptyState, Screen } from '@/components/ui';
import { useFreshDriverProfile } from '@/driver/use-application';
import { interpolate, useI18n } from '@/i18n/i18n';
import { greetingPeriod, isoDateInAddis } from '@/lib/format';
import { useSession } from '@/session/session';
import { colors } from '@/theme/tokens';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { tripsAhead } from '@/trips/view';

const LATER = 4;

/**
 * D02 Driver home (Figma 23:124, 72:1697, 72:1740): the next trip, the ones after it and publishing. The map, manifest
 * and start button come with the ride lifecycle (M3c), the peak-hour prompt with M5.
 */
export default function DriverToday() {
  const { m } = useI18n();
  const router = useRouter();
  const { session, canPublish } = useSession();
  const now = useNow();
  // Keeps the role and publishing permission in step with the server while driving.
  const profile = useFreshDriverProfile();
  const query = useUpcomingRides();
  useFresh(query.refetch);
  const pull = usePull(() => Promise.all([query.refetch(), profile.refetch()]));

  const greeting = { morning: m.home.greetingMorning, afternoon: m.home.greetingAfternoon, evening: m.home.greetingEvening }[greetingPeriod(now)];
  const name = session.status === 'signedIn' ? session.user.firstName : null;
  const trips = tripsAhead(query.data ?? []);
  const [next, ...others] = trips;
  const today = trips.filter((ride) => isoDateInAddis(ride.departureAt) === isoDateInAddis(now)).length;

  return (
    <Screen title={name ? `${greeting}, ${name}` : greeting} refreshControl={<RefreshControl {...pull} />}>
      <PublishNotice />
      {query.data ? (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {next ? (
            <>
              <AppText variant="body" color={colors.gray}>
                {today === 0 ? m.trips.greetingNone : today === 1 ? m.trips.greetingCountOne : interpolate(m.trips.greetingCount, { count: today })}
              </AppText>
              <NextTripCard ride={next} now={now} />
            </>
          ) : (
            <EmptyState icon="car" title={m.trips.noneTitle} body={m.trips.noneBody} />
          )}
        </>
      ) : query.isError ? (
        <LoadFailed title={m.trips.loadFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
      {canPublish ? <Button variant="secondary" icon="plus" label={m.trips.publish} onPress={() => router.push('/driving/publish')} /> : null}
      {others.length > 0 ? (
        <>
          <AppText variant="heading" accessibilityRole="header">
            {m.trips.later}
          </AppText>
          <TripsByDay rides={others.slice(0, LATER)} now={now} />
        </>
      ) : null}
      {others.length > LATER ? <Button variant="ghost" label={m.trips.allTrips} onPress={() => router.push('/trips')} /> : null}
    </Screen>
  );
}
