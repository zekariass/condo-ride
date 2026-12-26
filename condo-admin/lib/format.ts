/** Display formatting. Values are stored as UTC / SI units; the console shows Addis Ababa local time. */

export const ADDIS_TZ = "Africa/Addis_Ababa";

export function formatKm(meters: number | null | undefined): string | null {
  if (meters == null) return null;
  if (meters < 1000) return `${Math.round(meters)} m`;
  const km = meters / 1000;
  return `${km < 10 ? km.toFixed(1).replace(/\.0$/, "") : Math.round(km)} km`;
}

export function formatDuration(seconds: number | null | undefined): string | null {
  if (seconds == null) return null;
  const min = Math.round(seconds / 60);
  if (min < 60) return `${min} min`;
  const h = Math.floor(min / 60);
  const m = min % 60;
  return m ? `${h} h ${m} min` : `${h} h`;
}

/** "+6 min" offset from the first stop. */
export function formatOffset(seconds: number): string {
  return `+${Math.round(seconds / 60)} min`;
}

const dateTime = new Intl.DateTimeFormat("en-GB", {
  timeZone: ADDIS_TZ,
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

/** "25 Dec 2026, 09:30" in Addis Ababa time. */
export function formatAddisDateTime(iso: string): string {
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : dateTime.format(d);
}

const timeOnly = new Intl.DateTimeFormat("en-GB", { timeZone: ADDIS_TZ, hour: "2-digit", minute: "2-digit", hourCycle: "h23" });

/** "09:30" in Addis Ababa time. */
export function formatAddisTime(iso: string): string {
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : timeOnly.format(d);
}

const timeWithSeconds = new Intl.DateTimeFormat("en-GB", { timeZone: ADDIS_TZ, hour: "2-digit", minute: "2-digit", second: "2-digit", hourCycle: "h23" });

/** "09:30:14" in Addis Ababa time. */
export function formatAddisSeconds(iso: string): string {
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : timeWithSeconds.format(d);
}

export function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  return ((parts[0]?.[0] ?? "") + (parts.length > 1 ? parts[parts.length - 1][0] : "")).toUpperCase() || "?";
}

const dateOnly = new Intl.DateTimeFormat("en-GB", { timeZone: ADDIS_TZ, day: "numeric", month: "short", year: "numeric" });
const calendarDay = new Intl.DateTimeFormat("en-GB", { timeZone: "UTC", day: "numeric", month: "short", year: "numeric" });

/** "25 Dec 2026" for an instant, in Addis Ababa time. */
export function formatAddisDate(iso: string): string {
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : dateOnly.format(d);
}

const dayMonth = new Intl.DateTimeFormat("en-GB", { timeZone: ADDIS_TZ, day: "numeric", month: "short" });

/** "30 Dec" for an instant, in Addis Ababa time. */
export function formatAddisDayMonth(iso: string): string {
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : dayMonth.format(d);
}

/** "14 Mar 2028" for a calendar date (`YYYY-MM-DD`, no time zone). */
export function formatDay(day: string): string {
  const d = new Date(`${day}T00:00:00Z`);
  return Number.isNaN(d.getTime()) ? day : calendarDay.format(d);
}

/** "3 AA B45678": plate code, region, number. */
export function formatPlate(v: { plateCode: string; plateRegion: string; plateNumber: string }): string {
  return `${v.plateCode} ${v.plateRegion} ${v.plateNumber}`;
}

/** Addis Ababa is UTC+3 all year. "2027-01-01T00:00" (a datetime-local value, Addis wall clock) → UTC ISO, or null. */
export function addisLocalToIso(local: string): string | null {
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(local)) return null;
  const d = new Date(`${local}:00+03:00`);
  return Number.isNaN(d.getTime()) ? null : d.toISOString();
}

/** UTC ISO → the datetime-local value of the same instant in Addis Ababa. */
export function isoToAddisLocal(iso: string): string {
  const t = Date.parse(iso);
  return Number.isNaN(t) ? "" : new Date(t + 3 * 3600_000).toISOString().slice(0, 16);
}
