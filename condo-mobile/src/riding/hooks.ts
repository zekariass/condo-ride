import { useEffect, useState } from 'react';

import { secondsLeft, type HeldQuote } from './quote';

/** Seconds until the fare has to be asked for again, moving every second; null without a quote. */
export function useSecondsLeft(quote: HeldQuote | null): number | null {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!quote) return;
    const tick = () => setNow(Date.now());
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [quote]);
  return quote ? secondsLeft(quote, now) : null;
}
