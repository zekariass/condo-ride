/** An app older than the server supports has to be updated, but nobody is left standing on the way. */
import { useEffect } from 'react';
import { AppState } from 'react-native';
import Constants from 'expo-constants';

import type { Booking } from '@/api/booking-types';
import { useUpcomingBookings } from '@/api/bookings';
import { queryClient, queryKeys, useAppConfig } from '@/api/queries';
import type { DriverRide } from '@/api/ride-types';
import { useUpcomingRides } from '@/api/rides';
import { isOlder } from '@/lib/version';
import { followable } from '@/riding/follow';
import { useNow } from '@/trips/hooks';
import { runningRide } from '@/running/runs';
import { isTimeToRun } from '@/trips/view';

import { useSession } from './session';

/** While the server cannot be asked, the app is not called too old. */
export function useTooOld(): boolean {
  const { data } = useAppConfig();
  useEffect(() => {
    const subscription = AppState.addEventListener('change', (state) => {
      if (state === 'active') void queryClient.refetchQueries({ queryKey: queryKeys.appConfig, stale: true });
    });
    return () => subscription.remove();
  }, []);
  const version = Constants.expoConfig?.version;
  return !!data && !!version && isOlder(version, data.minSupportedVersion);
}

/** On a trip, waiting for a driver's answer, or an hour or less before one: they need the app now, old or not. */
export function needsApp(bookings: Pick<Booking, 'status' | 'ride'>[], rides: Pick<DriverRide, 'status' | 'departureAt'>[], now: Date): boolean {
  return bookings.some((booking) => booking.status === 'PENDING_DRIVER_APPROVAL' || followable(booking, now.getTime())) || rides.some((ride) => isTimeToRun(ride, now));
}

/** Null: not known yet. */
export function useNeedsApp(): boolean | null {
  const { session, canDrive } = useSession();
  const now = useNow();
  const { query, bookings, saved } = useUpcomingBookings();
  const rides = useUpcomingRides(canDrive);
  if (session.status !== 'signedIn') return false;
  if (needsApp(bookings ?? [], rides.data ?? [], now)) return true;
  // What the phone remembers of a trip counts only while the server does not say.
  if (canDrive && !rides.data && runningRide()) return true;
  return (query.isPending && !saved) || (canDrive && rides.isPending) ? null : false;
}
