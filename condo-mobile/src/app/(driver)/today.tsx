import { RefreshControl } from 'react-native';
import { useRouter } from 'expo-router';

import { useWallet } from '@/api/earnings';
import { queryClient } from '@/api/queries';
import { rideKeys, useUpcomingRides } from '@/api/rides';
import { Notice, Loading } from '@/components/driver/parts';
import { PublishNotice } from '@/components/driver/entry';
import { CashNotice } from '@/components/earnings/parts';
import { LoadFailed } from '@/components/trips/parts';
import { MessagesBell, PushNotice } from '@/components/messages/parts';
import { DemandCard } from '@/components/trips/demand-card';
import { NextTripCard, TripsByDay } from '@/components/trips/ride-cards';
import { AppText, Button, EmptyState, Screen } from '@/components/ui';
import { useFreshDriverProfile } from '@/driver/use-application';
import { interpolate, useI18n } from '@/i18n/i18n';
import { greetingPeriod, isoDateInAddis } from '@/lib/format';
import { useSession } from '@/session/session';
import { colors } from '@/theme/tokens';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { isTimeToRun, tripsAhead } from '@/trips/view';
import { useSharing } from '@/running/hooks';

const LATER = 4;
const rereadDemand = () => queryClient.invalidateQueries({ queryKey: rideKeys.demand });

/**
 * D02 Driver home (Figma 23:124, 72:1697, 72:1740, 87:680, 94:1182): the next trip, the ones after it, publishing and where riders
 * need seats. From an hour before departure the way to running it. The map comes with W-9.
 */
export default function DriverToday() {
  const { m } = useI18n();
  const router = useRouter();
  const { session, canPublish } = useSession();
  const now = useNow();
  const sharing = useSharing();
  // Keeps the role and publishing permission in step with the server while driving.
  const profile = useFreshDriverProfile();
  const query = useUpcomingRides();
  const wallet = useWallet();
  useFresh(query.refetch);
  useFresh(wallet.refetch);
  const pull = usePull(() => Promise.all([query.refetch(), profile.refetch(), wallet.refetch(), rereadDemand()]));

  const greeting = { morning: m.home.greetingMorning, afternoon: m.home.greetingAfternoon, evening: m.home.greetingEvening }[greetingPeriod(now)];
  const name = session.status === 'signedIn' ? session.user.firstName : null;
  const trips = tripsAhead(query.data ?? []);
  const [next, ...others] = trips;
  const today = trips.filter((ride) => isoDateInAddis(ride.departureAt) === isoDateInAddis(now)).length;

  return (
    <Screen title={name ? `${greeting}, ${name}` : greeting} action={<MessagesBell />} refreshControl={<RefreshControl {...pull} />}>
      <PublishNotice />
      <CashNotice />
      <PushNotice driving />
      {query.data ? (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {next ? (
            <>
              <AppText variant="body" color={colors.gray}>
                {today === 0 ? m.trips.greetingNone : today === 1 ? m.trips.greetingCountOne : interpolate(m.trips.greetingCount, { count: today })}
              </AppText>
              <NextTripCard ride={next} now={now} />
              {isTimeToRun(next, now) ? (
                <>
                  {sharing === 'sharing' ? <Notice icon="location" body={m.run.sharing} /> : null}
                  <Button icon="route" label={m.run.openTrip} onPress={() => router.push({ pathname: '/driving/run/[id]', params: { id: next.id } })} />
                </>
              ) : null}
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
      {canPublish ? <DemandCard now={now} /> : null}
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
