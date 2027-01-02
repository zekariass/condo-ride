import { Platform } from 'react-native';
import { dismissBrowser } from 'expo-web-browser';

/**
 * The page people come back from after paying opens the bare `condoride://` (condo-website/lib/payment-return.ts): the
 * app stays on the screen it was on, which is the one that waits for the payment. Any other link goes where it says.
 */
export function redirectSystemPath({ path, initial }: { path: string; initial: boolean }): string | null {
  if (initial || !/^condoride:\/*$/.test(path)) return path;
  // On iOS the payment page lies over the app; on Android it is another app, which is left by now.
  if (Platform.OS === 'ios') void dismissBrowser().catch(() => undefined);
  return null;
}
