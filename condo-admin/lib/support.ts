/** Words for the support desk that depend on more than one value. No imports, so `npm test` can run it. */

/** How long somebody has been waiting, by the server's clock: "under 1 min", "42 min", "3 h", "2 days". */
export function waited(since: string, now: string): string {
  const min = Math.max(0, Math.floor((Date.parse(now) - Date.parse(since)) / 60_000));
  if (min < 1) return "under 1 min";
  if (min < 60) return `${min} min`;
  const h = Math.floor(min / 60);
  return h < 48 ? `${h} h` : `${Math.floor(h / 24)} days`;
}

type Filters = { status: string; desk?: string; mine?: boolean; query?: string };

/** The address of a list; what is usual is left out. A search is about all of them, so it takes nothing else along. */
export function supportHref({ status, desk, mine, query }: Filters): string {
  const qs = new URLSearchParams();
  if (query) qs.set("query", query);
  else {
    if (status !== "OPEN") qs.set("status", status);
    if (desk) qs.set("team", desk);
    if (mine) qs.set("mine", "1");
  }
  const s = qs.toString();
  return s ? `/support?${s}` : "/support";
}
