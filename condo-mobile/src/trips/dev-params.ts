/**
 * DEVELOPMENT ONLY: `open` shows a sheet and `press` uses the main button, so every state can be looked at from a link
 * (src/dev/trips-fixture.ts). Always empty in production bundles, where __DEV__ is false.
 * `scroll=end` shows the bottom of a screen; `tag` chooses what a rating says; `link` changes with every link, to start a screen again.
 */
import { useLocalSearchParams } from 'expo-router';

export function useDevParams(): { open?: string; press?: string; scroll?: string; tag?: string; link?: string } {
  const { open, press, scroll, tag, n } = useLocalSearchParams<Record<'open' | 'press' | 'scroll' | 'tag' | 'n', string | undefined>>();
  return __DEV__ ? { open, press, scroll, tag, link: [open, press, scroll, tag, n].join() } : {};
}
