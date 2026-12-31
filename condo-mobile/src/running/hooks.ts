import { useEffect, useMemo, useState, useSyncExternalStore } from 'react';
import { AppState } from 'react-native';
import { useQuery } from '@tanstack/react-query';

import { useUpcomingRides } from '@/api/rides';
import { runKeys } from '@/api/runs';
import type { Spot } from '@/map/geo';
import { pause } from '@/storage/low-data';

import { serverNow } from './clock';
import { fetchRun, locationSharer, runningRide, runQueue, runStore } from './runs';
import { runView } from './view';

const RUNNING_POLL_MS = 20_000;
const WAITING_POLL_MS = 60_000;
/** Before departure the manifest is on the phone, whether or not the driver opened the trip. */
const KEEP_AHEAD_MS = 2 * 3_600_000;

/** The server's time, every second. */
export function useTick(): number {
  const [now, setNow] = useState(serverNow);
  useEffect(() => {
    const timer = setInterval(() => setNow(serverNow()), 1000);
    return () => clearInterval(timer);
  }, []);
  return now;
}

export function useLocalRun(rideId: string) {
  return useSyncExternalStore(runStore.subscribe, () => runStore.run(rideId));
}

export const useOffline = () => useSyncExternalStore(runStore.subscribe, runStore.offline);
export const useSharing = () => useSyncExternalStore(locationSharer.subscribe, locationSharer.sharing);
export const useUnsent = () => useSyncExternalStore(runStore.subscribe, () => runQueue.unsent());
export const useRunningRide = () => useSyncExternalStore(runStore.subscribe, runningRide);

/** The query only says how reading went; what it read is in the store. */
function useRunQuery(rideId: string | null, everyMs: number) {
  return useQuery({
    queryKey: runKeys.run(rideId ?? ''),
    queryFn: () => fetchRun(rideId as string),
    enabled: rideId !== null,
    staleTime: 5_000,
    refetchInterval: () => pause(everyMs),
    refetchOnWindowFocus: true,
  });
}

export function useRun(rideId: string) {
  const local = useLocalRun(rideId);
  const query = useRunQuery(rideId, RUNNING_POLL_MS);
  const view = useMemo(() => runView(local), [local]);
  return { view, actions: local.actions, completion: local.completion, query };
}

/** Who is on a trip that is still ahead; also for the lists, where the trip has not been opened. */
export function useRiders(rideId: string) {
  const local = useLocalRun(rideId);
  useRunQuery(rideId, WAITING_POLL_MS);
  return useMemo(() => runView(local), [local]);
}

/** Where the phone is, while it shares that; looked at every other second. */
export function usePosition(): Spot | null {
  const [at, setAt] = useState<Spot | null>(() => locationSharer.recent() ?? null);
  useEffect(() => {
    const timer = setInterval(() => {
      const next = locationSharer.recent() ?? null;
      setAt((old) => (old && next && old.lat === next.lat && old.lng === next.lng ? old : next));
    }, 2000);
    return () => clearInterval(timer);
  }, []);
  return at;
}

/** Mounted once for a signed-in driver: keeps the running trip fresh, its position shared and the queue moving. */
export function RunKeeper(): null {
  const running = useRunningRide();
  const upcoming = useUpcomingRides();
  const soon = upcoming.data?.find((ride) => {
    const left = Date.parse(ride.departureAt) - upcoming.dataUpdatedAt;
    return ['PUBLISHED', 'READY_TO_DEPART', 'IN_PROGRESS'].includes(ride.status) && left < KEEP_AHEAD_MS;
  });
  const rideId = running ?? soon?.id ?? null;
  useRunQuery(rideId, running ? RUNNING_POLL_MS : WAITING_POLL_MS);

  useEffect(() => {
    void locationSharer.share(running);
  }, [running]);

  useEffect(() => {
    const subscription = AppState.addEventListener('change', (state) => {
      if (state !== 'active') return;
      void runQueue.sync();
      // Back from the settings, where location may have been allowed.
      void locationSharer.share(runningRide());
    });
    return () => {
      subscription.remove();
      locationSharer.stop();
    };
  }, []);
  return null;
}
