/**
 * Refresh token in the platform secure store (Keychain / Keystore), never in plain storage.
 * The short-lived access token stays in memory only. Used from M1 (phone OTP sign-in).
 */
import * as SecureStore from 'expo-secure-store';

const REFRESH_TOKEN_KEY = 'auth.refreshToken';

const OPTIONS: SecureStore.SecureStoreOptions = {
  keychainAccessible: SecureStore.AFTER_FIRST_UNLOCK_THIS_DEVICE_ONLY,
};

export const tokenStore = {
  async getRefreshToken(): Promise<string | null> {
    return SecureStore.getItemAsync(REFRESH_TOKEN_KEY, OPTIONS);
  },
  async setRefreshToken(token: string): Promise<void> {
    await SecureStore.setItemAsync(REFRESH_TOKEN_KEY, token, OPTIONS);
  },
  async clear(): Promise<void> {
    await SecureStore.deleteItemAsync(REFRESH_TOKEN_KEY, OPTIONS);
  },
};
