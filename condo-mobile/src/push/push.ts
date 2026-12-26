/**
 * Push messages on this phone (expo-notifications). They need an EAS project id and a build of our own: in Expo Go, on
 * the web or without the id nothing here does anything, the library is not even loaded, and nobody is asked. The inbox
 * works all the same.
 */
import { isRunningInExpoGo } from 'expo';
import Constants from 'expo-constants';
import Storage from 'expo-sqlite/kv-store';
import { Linking, Platform } from 'react-native';

import { api, unwrap } from '@/api/client';
import type { Messages } from '@/i18n/en';
import { tokenStore } from '@/session/token-store';

import { permissionOf, syncRegistration, type Permission, type Registered } from './registration';

type Library = typeof import('expo-notifications');

/** `unavailable`: this build cannot receive any. `unknown`: not looked at yet. */
export type PushState = Permission | 'unavailable' | 'unknown';

const KEY = 'push.v1';
const projectId: string | undefined = Constants.expoConfig?.extra?.eas?.projectId ?? Constants.easConfig?.projectId;
const appVersion = Constants.expoConfig?.version ?? '';
export const pushAvailable = !!projectId && Platform.OS !== 'web' && !isRunningInExpoGo();

/** Loaded on first use only: importing it in Expo Go already warns. */
export function library(): Library | null {
  // eslint-disable-next-line @typescript-eslint/no-require-imports
  return pushAvailable ? (require('expo-notifications') as Library) : null;
}

let state: PushState = pushAvailable ? 'unknown' : 'unavailable';
let pretended: PushState | null = null;
const listeners = new Set<() => void>();
let userId: string | null = null;
/** One thing at a time, so that signing out and in again cannot overtake each other. */
let work: Promise<unknown> = Promise.resolve();

function show(next: PushState): void {
  if (next === state) return;
  state = next;
  listeners.forEach((listener) => listener());
}

function queued<T>(task: () => Promise<T>): Promise<T | undefined> {
  const done = work.then(task).catch(() => undefined);
  work = done;
  return done;
}

function registered(): Registered | null {
  try {
    return JSON.parse(Storage.getItemSync(KEY) ?? 'null') as Registered | null;
  } catch {
    return null;
  }
}

function remember(value: Registered | null): void {
  try {
    if (value) Storage.setItemSync(KEY, JSON.stringify(value));
    else Storage.removeItemSync(KEY);
  } catch {
    // Told again the next time.
  }
}

async function permission(lib: Library, ask = false): Promise<Permission> {
  const answer = ask ? await lib.requestPermissionsAsync({ ios: { allowAlert: true, allowSound: true, allowBadge: false } }) : await lib.getPermissionsAsync();
  const { PROVISIONAL, EPHEMERAL } = lib.IosAuthorizationStatus;
  return permissionOf({
    granted: answer.granted,
    canAskAgain: answer.canAskAgain,
    provisional: answer.ios?.status === PROVISIONAL || answer.ios?.status === EPHEMERAL,
  });
}

async function sync(lib: Library): Promise<void> {
  const person = userId;
  if (!person) return;
  const now = await syncRegistration(person, appVersion, {
    permission: () => permission(lib),
    token: async () => (await lib.getExpoPushTokenAsync({ projectId })).data,
    tell: async (pushToken) => {
      const deviceId = await tokenStore.deviceId();
      await unwrap(
        api.PUT('/v1/me/devices/{deviceId}', { params: { path: { deviceId } }, body: { platform: Platform.OS === 'ios' ? 'IOS' : 'ANDROID', pushToken, appVersion } }),
      );
    },
    registered,
    remember,
    now: Date.now,
    current: () => userId === person,
  });
  if (userId === person) show(now);
}

export const push = {
  state: (): PushState => pretended ?? state,
  subscribe(listener: () => void): () => void {
    listeners.add(listener);
    return () => listeners.delete(listener);
  },

  /** Somebody is signed in: tells the server where to reach them, if messages are allowed already. */
  open(person: string): void {
    userId = person;
    push.refresh();
  },

  /** Permission and address can both change while the app is away. */
  refresh(): void {
    const lib = library();
    if (lib) void queued(() => sync(lib));
  },

  /** After somebody asked to be told about something. `off` becomes a question by the phone; `blocked` opens its settings. */
  async turnOn(): Promise<void> {
    const lib = library();
    if (!lib) return;
    if (state === 'blocked') {
      await Linking.openSettings().catch(() => {});
      return;
    }
    await queued(async () => {
      if ((await permission(lib)) === 'off') await permission(lib, true);
      await sync(lib);
    });
  },

  /** Asks once, after an alert was saved. Somebody who has said no is not asked again. */
  async offer(): Promise<void> {
    if (state === 'off') await push.turnOn();
  },

  /**
   * Nobody is signed in any more. The server forgets the address at sign-out; giving it up here too stops messages when
   * that request was lost. What is still on the lock screen belonged to the person who left.
   */
  close(): void {
    userId = null;
    const lib = library();
    if (!lib) return;
    show('unknown');
    remember(null);
    void queued(async () => {
      lib.clearLastNotificationResponse();
      await Promise.allSettled([lib.dismissAllNotificationsAsync(), lib.setAutoServerRegistrationEnabledAsync(false), lib.unregisterForNotificationsAsync()]);
    });
  },

  /** Android shows a kind of message only through its channel; people can silence each one. The server names them. */
  async channels(m: Messages): Promise<void> {
    const lib = library();
    if (!lib || Platform.OS !== 'android') return;
    const { HIGH, DEFAULT } = lib.AndroidImportance;
    await Promise.allSettled([
      lib.setNotificationChannelAsync('trips', { name: m.messages.channelTrips, importance: HIGH }),
      lib.setNotificationChannelAsync('alerts', { name: m.messages.channelAlerts, importance: HIGH }),
      lib.setNotificationChannelAsync('default', { name: m.messages.channelOther, importance: DEFAULT }),
    ]);
  },

  /** Development builds only: shows a state without a build that can receive messages. */
  pretend(next: PushState | null): void {
    if (!__DEV__) return;
    pretended = next;
    listeners.forEach((listener) => listener());
  },
};
