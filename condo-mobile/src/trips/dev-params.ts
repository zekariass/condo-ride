/**
 * DEVELOPMENT ONLY: `open` shows a sheet and `press` uses the main button, so every state can be looked at from a link
 * (src/dev/trips-fixture.ts). Always empty in production bundles, where __DEV__ is false.
 * `scroll=end` shows the bottom of a screen; `link` changes with every link, to start a screen again.
 */
import { useLocalSearchParams } from 'expo-router';

export function useDevParams(): { open?: string; press?: string; scroll?: string; link?: string } {
  const { open, press, scroll, n } = useLocalSearchParams<Record<'open' | 'press' | 'scroll' | 'n', string | undefined>>();
  return __DEV__ ? { open, press, scroll, link: [open, press, scroll, n].join() } : {};
}
