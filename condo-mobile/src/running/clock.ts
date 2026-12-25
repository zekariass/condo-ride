/**
 * The server's clock on this phone. Phones are often minutes wrong; countdowns, waiting times and the times recorded
 * with a driver's actions must not be.
 */
let offsetMs = 0;

export const serverNow = (): number => Date.now() + offsetMs;

/** From an answer that has just arrived with the server's time in it. */
export function learnServerTime(instant: string): void {
  const server = Date.parse(instant);
  if (!Number.isNaN(server)) offsetMs = server - Date.now();
}

export const clockOffsetMs = (): number => offsetMs;

/** What was known when the app was last open, until the server is asked again. */
export function restoreClock(savedOffsetMs: number): void {
  offsetMs = savedOffsetMs;
}
