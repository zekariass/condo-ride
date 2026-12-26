/** The one store, queue and location sharer of this phone, with their real ports. */
import * as Crypto from 'expo-crypto';
import * as Location from 'expo-location';

import { ApiError, NETWORK_ERROR } from '@/api/client';
import { moneyChanged } from '@/api/earnings';
import { queryClient } from '@/api/queries';
import { rideKeys } from '@/api/rides';
import { runApi } from '@/api/runs';
import type { RunEventDetail } from '@/api/run-types';

import { clockOffsetMs, learnServerTime, restoreClock, serverNow } from './clock';
import { LocationSharer } from './location';
import { RunQueue } from './queue';
import { RunStore } from './store';
import { runView } from './view';

const DAY_MS = 24 * 3_600_000;

export const runStore = new RunStore();

export const locationSharer = new LocationSharer({
  now: serverNow,
  async watch(onFix) {
    const { granted } = await Location.getForegroundPermissionsAsync();
    if (!granted || !(await Location.hasServicesEnabledAsync())) return null;
    // The sharer decides what to keep; asking for less would also stop the updates of a waiting vehicle.
    return Location.watchPositionAsync({ accuracy: Location.Accuracy.High, timeInterval: 5_000, distanceInterval: 0 }, onFix);
  },
  locate: () => Location.getCurrentPositionAsync({ accuracy: Location.Accuracy.High }),
  async send(rideId, points) {
    try {
      await runApi.locations(rideId, points);
      runQueue.networkSeen(true);
      return 'sent';
    } catch (error) {
      if (!(error instanceof ApiError)) return 'later';
      const { status } = error.problem;
      if (error.code === NETWORK_ERROR || status >= 500 || status === 401 || status === 429) return 'later';
      // The trip may have ended without this phone.
      void queryClient.invalidateQueries({ queryKey: rideKeys.rides });
      return 'refused';
    }
  },
  mayRunOnServer(rideId) {
    const status = runStore.run(rideId).snapshot?.ride.status;
    return status === 'READY_TO_DEPART' || status === 'IN_PROGRESS';
  },
});

export const runQueue = new RunQueue(runStore, {
  newId: () => Crypto.randomUUID(),
  now: serverNow,
  location: () => locationSharer.recent(),
  sendEvents: (rideId, events) => runApi.events(rideId, events),
  sendCommand(rideId, type, key, at) {
    if (type === 'READY') return runApi.ready(rideId, key);
    // Its commission is owed from now on; also when only the answer was lost.
    return type === 'START' ? runApi.start(rideId, key, at) : runApi.complete(rideId, key, at).finally(moneyChanged);
  },
  rideStatus: async (rideId) => (await runApi.ride(rideId)).status,
  onAnswered: () => void queryClient.invalidateQueries({ queryKey: rideKeys.rides }),
});

/** Reads a trip for the phone. Its answer is in the store, together with what was done here since. */
export async function fetchRun(rideId: string): Promise<number> {
  const owner = runStore.owner;
  const requestedAt = Date.now();
  try {
    const [ride, manifest, live] = await Promise.all([
      runApi.ride(rideId),
      runApi.manifest(rideId),
      // Only places, expected times and how long to wait come from here; the trip runs without them.
      runApi.live(rideId).catch(() => null),
    ]);
    if (owner === null || runStore.owner !== owner) return requestedAt;
    learnServerTime(manifest.generatedAt);
    const before = runStore.run(rideId).snapshot;
    const liveStops = live?.stops ?? before?.liveStops;
    const waitMinutes = live?.waitMinutes ?? before?.waitMinutes;
    runStore.setSnapshot(rideId, { requestedAt, offsetMs: clockOffsetMs(), ride, manifest, ...(liveStops ? { liveStops } : {}), ...(waitMinutes ? { waitMinutes } : {}) });
    runQueue.networkSeen(true);
    return requestedAt;
  } catch (error) {
    if (error instanceof ApiError && error.code === NETWORK_ERROR) runQueue.networkSeen(false);
    throw error;
  }
}

/** The trip that is running now: its position is shared and its manifest kept fresh. */
export function runningRide(): string | null {
  const running = runStore
    .all()
    .flatMap(([, run]) => runView(run) ?? [])
    .filter((view) => view.status === 'READY_TO_DEPART' || view.status === 'IN_PROGRESS')
    .sort((a, b) => Date.parse(b.ride.departureAt) - Date.parse(a.ride.departureAt));
  return (running.find((view) => view.status === 'IN_PROGRESS') ?? running[0])?.ride.id ?? null;
}

export const record = (rideId: string, detail: RunEventDetail) => runQueue.record(rideId, detail);

/** Asks once; a phone that refused before opens nothing, then the settings are the way. */
export async function allowLocation(rideId: string): Promise<'granted' | 'settings'> {
  const { granted } = await Location.requestForegroundPermissionsAsync();
  if (granted) await locationSharer.share(rideId);
  return granted && locationSharer.sharing() !== 'denied' ? 'granted' : 'settings';
}

/** Follows the session. Trouble with the phone's storage never keeps anybody from signing in or out. */
export const runSession = {
  open(userId: string): void {
    try {
      runQueue.open(userId);
      runStore.forgetBefore(Date.now() - DAY_MS);
      restoreClock(runStore.all().at(-1)?.[1].snapshot?.offsetMs ?? 0);
    } catch {
      // Running a trip then says that it cannot be kept.
    }
  },
  /** Ended by the server or found ended: unsent actions wait for the same person. */
  close(): void {
    locationSharer.stop();
    try {
      runQueue.close();
    } catch {
      // Nothing to show any more either way.
    }
  },
  /** Signed out by the person, who was told about unsent actions. */
  clear(): void {
    locationSharer.stop();
    try {
      runQueue.clear();
    } catch {
      // The next person signing in removes it.
    }
  },
};
