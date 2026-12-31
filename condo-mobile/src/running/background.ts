/**
 * The phone's positions while a trip runs, also when the driver has the map app in front or the screen is locked
 * (technical design §15). Permission "while using the app" is enough for both, because it starts with the app open:
 * Android shows a notification for as long as it goes on, iOS its blue location sign. Closing the app ends it.
 */
import * as Location from 'expo-location';
import * as TaskManager from 'expo-task-manager';
import { AppState, Platform } from 'react-native';

import { currentMessages } from '@/i18n/i18n';
import { colors } from '@/theme/tokens';

import type { Fix } from './location';

const TASK = 'trip-position';
const EVERY = { accuracy: Location.Accuracy.High, timeInterval: 5_000, distanceInterval: 0 };

type Listener = (fixes: Fix[]) => void;

let listener: Listener | null = null;
let last: Promise<unknown> = Promise.resolve();

/** Starting and stopping never overtake each other. */
function inTurn<T>(step: () => Promise<T>): Promise<T> {
  const next = last.then(step);
  last = next.catch(() => undefined);
  return next;
}

const stopUnused = () =>
  inTurn(async () => {
    if (!listener && (await Location.hasStartedLocationUpdatesAsync(TASK))) await Location.stopLocationUpdatesAsync(TASK);
  }).catch(() => undefined);

if (Platform.OS !== 'web') {
  // Has to be defined while the app loads, not in a component.
  TaskManager.defineTask<{ locations?: Fix[] }>(TASK, async ({ data, error }) => {
    if (error) return;
    if (!listener) return void (await stopUnused());
    if (data.locations?.length) listener(data.locations);
  });
  // The phone keeps the task when the app is killed, and starts it again with the app: only a trip may do that.
  void stopUnused();
}

/** Null in the background, where neither system lets it start: the sharer asks again when the app is back. */
export function watchTrip(onFixes: Listener): Promise<{ remove(): void } | null> {
  return inTurn(async () => {
    if (AppState.currentState === 'background') return null;
    const m = currentMessages();
    const mine: Listener = (fixes) => onFixes(fixes);
    listener = mine;
    try {
      // The sharer decides what to keep; asking for less would also stop the updates of a waiting vehicle.
      await Location.startLocationUpdatesAsync(TASK, {
        ...EVERY,
        activityType: Location.ActivityType.AutomotiveNavigation,
        pausesUpdatesAutomatically: false,
        showsBackgroundLocationIndicator: true,
        foregroundService: {
          notificationTitle: m.run.sharingTitle,
          notificationBody: m.run.sharingNotification,
          notificationColor: colors.teal,
          killServiceOnDestroy: true,
        },
      });
    } catch {
      listener = null;
      // Better with the app open only than not at all.
      return Location.watchPositionAsync(EVERY, (fix) => onFixes([fix]));
    }
    return {
      remove() {
        if (listener !== mine) return;
        listener = null;
        void stopUnused();
      },
    };
  });
}
