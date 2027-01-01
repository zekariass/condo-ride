/** The one call for help of this phone, with its real ports. */
import { useCallback, useSyncExternalStore } from 'react';
import * as Location from 'expo-location';

import { ApiError, NETWORK_ERROR } from '@/api/client';
import { safetyApi, type PhonePosition } from '@/api/safety';
import { useFresh } from '@/trips/hooks';

import { SosKeeper, type SosState } from './sos';

const KNOWN_MS = 60_000;

const positionOf = ({ coords }: Location.LocationObject): PhonePosition => ({
  lat: Number(coords.latitude.toFixed(6)),
  lng: Number(coords.longitude.toFixed(6)),
  ...(coords.accuracy !== null && coords.accuracy >= 0 ? { accuracyM: Math.round(coords.accuracy) } : {}),
});

export const sosKeeper = new SosKeeper({
  async locate() {
    const { granted } = await Location.getForegroundPermissionsAsync();
    if (!granted) return null;
    try {
      // No dialog of Android's in the way of a call for help.
      return positionOf(await Location.getCurrentPositionAsync({ accuracy: Location.Accuracy.High, mayShowUserSettingsDialog: false }));
    } catch {
      const known = await Location.getLastKnownPositionAsync({ maxAge: KNOWN_MS });
      return known && positionOf(known);
    }
  },
  allowLocation: async () => (await Location.requestForegroundPermissionsAsync()).granted,
  send: safetyApi.callForHelp,
  read: safetyApi.openSos,
  moved: safetyApi.moved,
  safe: safetyApi.safe,
  isFinal(error) {
    if (!(error instanceof ApiError) || error.code === NETWORK_ERROR) return false;
    const { status } = error.problem;
    return status >= 400 && status < 500 && status !== 401 && status !== 408 && status !== 429;
  },
});

const NOTHING: SosState = { rideId: null, phase: 'none', sos: null, located: null };

/** The call for help on this ride, read again whenever the screen is looked at. */
export function useSos(rideId: string): SosState {
  const state = useSyncExternalStore(sosKeeper.subscribe, sosKeeper.now);
  useFresh(useCallback(() => sosKeeper.refresh(rideId), [rideId]));
  return state.rideId === rideId ? state : NOTHING;
}
