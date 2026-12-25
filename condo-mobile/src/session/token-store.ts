/**
 * Secrets in the platform secure store (Keychain / Keystore), never in plain storage: the refresh token, this
 * install's device id and the last profile seen (so the app opens signed in while offline). The short-lived
 * access token stays in memory only.
 */
import * as Crypto from 'expo-crypto';
import * as SecureStore from 'expo-secure-store';

const REFRESH_TOKEN_KEY = 'auth.refreshToken';
const PROFILE_KEY = 'auth.profile';
const DEVICE_ID_KEY = 'device.id';

const OPTIONS: SecureStore.SecureStoreOptions = {
  keychainAccessible: SecureStore.AFTER_FIRST_UNLOCK_THIS_DEVICE_ONLY,
};

let deviceId: Promise<string> | null = null;

export const tokenStore = {
  async getRefreshToken(): Promise<string | null> {
    return SecureStore.getItemAsync(REFRESH_TOKEN_KEY, OPTIONS);
  },
  async setRefreshToken(token: string): Promise<void> {
    await SecureStore.setItemAsync(REFRESH_TOKEN_KEY, token, OPTIONS);
  },
  async getProfile<T>(): Promise<T | null> {
    const raw = await SecureStore.getItemAsync(PROFILE_KEY, OPTIONS);
    if (!raw) return null;
    try {
      return JSON.parse(raw) as T;
    } catch {
      return null;
    }
  },
  async setProfile(profile: unknown): Promise<void> {
    await SecureStore.setItemAsync(PROFILE_KEY, JSON.stringify(profile), OPTIONS);
  },
  /** Signs this install out. The device id stays: it names the install, not the person. */
  async clear(): Promise<void> {
    await Promise.all([
      SecureStore.deleteItemAsync(REFRESH_TOKEN_KEY, OPTIONS),
      SecureStore.deleteItemAsync(PROFILE_KEY, OPTIONS),
    ]);
  },
  /** A random id created on first use; codes and refresh tokens are bound to it on the server. */
  deviceId(): Promise<string> {
    if (deviceId) return deviceId;
    const pending = (async () => {
      const existing = await SecureStore.getItemAsync(DEVICE_ID_KEY, OPTIONS);
      if (existing) return existing;
      const created = Crypto.randomUUID();
      await SecureStore.setItemAsync(DEVICE_ID_KEY, created, OPTIONS);
      return created;
    })();
    deviceId = pending;
    // A failed read or write is not remembered: the next call tries the secure store again.
    pending.catch(() => {
      if (deviceId === pending) deviceId = null;
    });
    return pending;
  },
};
