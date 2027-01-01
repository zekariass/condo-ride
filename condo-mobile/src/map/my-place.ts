/** Where the passenger is, for the map only: it stays on the phone. Asked for only when they touch the button. */
import * as Location from 'expo-location';
import { useFocusEffect } from 'expo-router';
import { useCallback, useState } from 'react';

import type { Spot } from './geo';

const KNOWN_MS = 2 * 60_000;

/** `ask`: Android may offer to switch on better positions, in a dialog over the screen. */
async function position(ask: boolean): Promise<Spot | null> {
  try {
    const found = (await Location.getLastKnownPositionAsync({ maxAge: KNOWN_MS })) ?? (await Location.getCurrentPositionAsync({ accuracy: Location.Accuracy.Balanced, mayShowUserSettingsDialog: ask }));
    return { lat: found.coords.latitude, lng: found.coords.longitude };
  } catch {
    // Location is switched off, or the phone cannot tell.
    return null;
  }
}

/** `undefined`: not known yet; `null`: not to be known. */
export function useMyPlace(): { me: Spot | null | undefined; locate: () => Promise<Spot | 'refused' | null> } {
  const [me, setMe] = useState<Spot | null>();
  useFocusEffect(
    useCallback(() => {
      let left = false;
      void (async () => {
        const allowed = await Location.getForegroundPermissionsAsync().catch(() => null);
        const found = allowed?.granted ? await position(false) : null;
        if (!left) setMe((known) => found ?? known ?? null);
      })();
      return () => {
        left = true;
      };
    }, []),
  );
  const locate = async () => {
    const { granted } = await Location.requestForegroundPermissionsAsync();
    if (!granted) return 'refused';
    const found = await position(true);
    if (found) setMe(found);
    return found;
  };
  return { me, locate };
}
