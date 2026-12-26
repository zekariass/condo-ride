/** Words for the safety desk that depend on more than one value. No imports, so `npm test` can run it. */

/** "10 seconds ago", "2 min ago", "3 h ago": how old, by the server's clock. */
export function ago(iso: string, now: string): string {
  const s = Math.max(0, Math.round((Date.parse(now) - Date.parse(iso)) / 1000));
  if (s < 60) return `${s} seconds ago`;
  const min = Math.floor(s / 60);
  if (min < 60) return `${min} min ago`;
  const h = Math.floor(min / 60);
  return h < 48 ? `${h} h ago` : `${Math.floor(h / 24)} days ago`;
}

export function mapLink({ lat, lng }: { lat: number; lng: number }): string {
  return `https://www.google.com/maps/search/?api=1&query=${lat},${lng}`;
}

export const coordinates = ({ lat, lng }: { lat: number; lng: number }) => `${lat.toFixed(5)}, ${lng.toFixed(5)}`;

/**
 * What the red bar on every page says. `null`: nothing. Not being able to look is said too, because an empty bar would mean
 * that nobody needs help.
 */
export function alarm(summary: { open: number } | null, failures: number): "waiting" | "blind" | null {
  if (summary && summary.open > 0) return "waiting";
  return failures >= 2 ? "blind" : null;
}
