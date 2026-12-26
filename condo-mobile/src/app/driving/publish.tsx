import { useState } from 'react';
import { useLocalSearchParams } from 'expo-router';

import { useDriverProfile } from '@/api/driver';
import type { DriverProfile } from '@/api/driver-types';
import { useRide, useRoutes, useUpcomingRides } from '@/api/rides';
import type { DriverRide, Route } from '@/api/ride-types';
import { PublishNotice } from '@/components/driver/entry';
import { Loading } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { LoadFailed } from '@/components/trips/parts';
import { PublishForm } from '@/components/trips/publish-form';
import { EmptyState } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { tripDraftStore } from '@/storage/trip-draft';
import { useDevParams } from '@/trips/dev-params';
import { approvedVehicles, askedDraft, lastTripOf, newDraft, restoreDraft, usableRoutes, wayBackDraft } from '@/trips/draft';

/**
 * D03 Publish a trip: loads what the form needs, then fills it with what was left unfinished, or with sensible
 * defaults. `wayBackOf` is a trip just published whose return is wanted; `routeId` and `departureAt` are of a trip that
 * riders need.
 */
export default function Publish() {
  const { m } = useI18n();
  const { session, canPublish } = useSession();
  const params = useLocalSearchParams<{ wayBackOf?: string; routeId?: string; departureAt?: string }>();
  const dev = useDevParams();
  const profile = useDriverProfile();
  const routes = useRoutes();
  const rides = useUpcomingRides();
  const userId = session.status === 'signedIn' ? session.user.id : null;

  const frame = (children: React.ReactNode) => <StepScreen title={m.trips.publish}>{children}</StepScreen>;
  if (!canPublish) return frame(<PublishNotice />);
  if (!userId || routes.isPending || profile.isPending || rides.isPending) return frame(<Loading />);
  if (!routes.data || !profile.data) {
    const retry = () => void Promise.all([routes.refetch(), profile.refetch()]);
    return frame(<LoadFailed title={m.trips.loadRoutesFailed} error={routes.error ?? profile.error} busy={routes.isFetching || profile.isFetching} onRetry={retry} />);
  }
  if (usableRoutes(routes.data).length === 0) return frame(<EmptyState icon="route" title={m.trips.noRoutesTitle} body={m.trips.noRoutesBody} />);
  if (approvedVehicles(profile.data.vehicles).length === 0) {
    return frame(<EmptyState icon="car" title={m.drive.cannotPublishTitle} body={m.drive.blockVehicle} />);
  }

  const props = { userId, routes: routes.data, profile: profile.data, rides: rides.data ?? [] };
  const ask = params.routeId && params.departureAt ? { routeId: params.routeId, departureAt: params.departureAt } : undefined;
  // In development a link with other parameters starts the form again.
  const key = dev.link;
  return params.wayBackOf ? <WayBack key={key} id={params.wayBackOf} {...props} /> : <Prepared key={key} {...props} ask={ask} />;
}

interface Ready {
  userId: string;
  routes: Route[];
  profile: DriverProfile;
  rides: DriverRide[];
}

function WayBack({ id, ...props }: Ready & { id: string }) {
  const { m } = useI18n();
  const ride = useRide(id);
  if (ride.isPending) {
    return (
      <StepScreen title={m.trips.publish}>
        <Loading />
      </StepScreen>
    );
  }
  return <Prepared {...props} ride={ride.data} />;
}

function Prepared({ userId, routes, profile, rides, ride, ask }: Ready & { ride?: DriverRide; ask?: { routeId: string; departureAt: string } }) {
  // Once per visit: refetches in the background must not touch what the driver is entering.
  const [start] = useState(() => {
    const now = new Date();
    const stored = tripDraftStore.load(userId);
    const wanted = stored?.attempt ? null : ride ? wayBackDraft(ride, routes, now) : ask ? askedDraft(ask, routes, now) : null;
    if (wanted) return { initial: wanted, pending: null };
    // An unanswered request is kept exactly as it was sent, so that it can be repeated.
    if (stored?.attempt) return { initial: stored.draft, pending: stored.attempt };
    if (stored) return { initial: restoreDraft(stored.draft, routes, profile.vehicles, now), pending: null };
    return { initial: newDraft(routes, tripDraftStore.last(userId) ?? lastTripOf(rides), now), pending: null };
  });
  return <PublishForm userId={userId} routes={routes} vehicles={profile.vehicles} {...start} />;
}
