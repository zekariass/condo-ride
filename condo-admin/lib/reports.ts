/**
 * Pure rules of the dashboard and the reports, checked by lib/reports.test.mjs. The API checks everything again. No
 * imports at run time, so Node can load this file alone.
 */
import type { ExportKind, HourSeats, ReportFigures, ReportTime, RouteReport } from "./api-types-m7d";

const DAY_MS = 86_400_000;

/** Both included, as in the API. */
export const MOST_DAYS: Record<ExportKind | "REPORT", number> = { REPORT: 92, TRIPS: 92, VEHICLES: 92, DRIVERS: 92, POSITIONS: 7, DRIVER_EARNINGS: 366 };

const isDay = (text: string | undefined): text is string => !!text && /^\d{4}-\d{2}-\d{2}$/.test(text) && !Number.isNaN(Date.parse(text));

/** The number of days from … to, both included. */
export const dayCount = (from: string, to: string): number => Math.round((Date.parse(to) - Date.parse(from)) / DAY_MS) + 1;

export type RangeError = "missing" | "future" | "order" | "long";

export function rangeError(from: string, to: string, today: string, kind: keyof typeof MOST_DAYS): RangeError | null {
  if (!isDay(from) || !isDay(to)) return "missing";
  if (to > today) return "future";
  if (from > to) return "order";
  return dayCount(from, to) > MOST_DAYS[kind] ? "long" : null;
}

export type ReportFilters = { from: string; to: string; communityId?: string; vehicleCategory?: string; time: ReportTime };

/** What the address asks for; this month until today when it says nothing. Dates stay as typed: the page explains wrong ones. */
export function readFilters(params: Record<string, string | string[] | undefined>, today: string): ReportFilters {
  const one = (name: string) => {
    const value = params[name];
    return (Array.isArray(value) ? value[0] : value) || undefined;
  };
  const to = one("to") ?? today;
  const time = one("time");
  return {
    from: one("from") ?? `${isDay(to) ? to.slice(0, 7) : today.slice(0, 7)}-01`,
    to,
    communityId: one("communityId"),
    vehicleCategory: one("vehicleCategory"),
    time: time === "PEAK" || time === "OFF_PEAK" ? time : "ALL",
  };
}

export function filterQuery(f: ReportFilters): string {
  const qs = new URLSearchParams({ from: f.from, to: f.to });
  if (f.communityId) qs.set("communityId", f.communityId);
  if (f.vehicleCategory) qs.set("vehicleCategory", f.vehicleCategory);
  if (f.time !== "ALL") qs.set("time", f.time);
  return qs.toString();
}

/** The A13 tabs and their pages. */
export const REPORT_PATHS = { routes: "/reports", exports: "/reports/exports" };
export type ReportTab = keyof typeof REPORT_PATHS;

/** In whole per cent; null when there was nothing before. */
export const growth = (now: number, before: number): number | null => (before > 0 ? Math.round(((now - before) / before) * 100) : null);

/** Zero and two or three round steps, the last one no higher above the highest bar than needed: 0, 50, 100. */
export function axis(highest: number): number[] {
  const upTo = [2, 3].map((steps) => {
    const least = Math.max(1, highest / steps);
    const size = 10 ** Math.floor(Math.log10(least));
    const step = [1, 2, 2.5, 5, 10].map((n) => n * size).find((n) => n >= least && Number.isInteger(n))!;
    return Array.from({ length: steps + 1 }, (_, i) => i * step);
  });
  return upTo[1].at(-1)! < upTo[0].at(-1)! ? upTo[1] : upTo[0];
}

/** Neighbouring peak hours together, as positions in the list. */
export function peakRuns(hours: Pick<HourSeats, "peak">[]): { start: number; length: number }[] {
  const runs: { start: number; length: number }[] = [];
  hours.forEach(({ peak }, i) => {
    const last = runs.at(-1);
    if (!peak) return;
    if (last && last.start + last.length === i) last.length++;
    else runs.push({ start: i, length: 1 });
  });
  return runs;
}

export type RouteState = "NO_TRIPS" | "HIGH_DEMAND" | "LOW_FILL" | "HEALTHY";

/** Fewer than three people could be chance; the app says "people are looking" from three on, too. */
const MANY = 3;
const FULL = 90;
const EMPTY = 50;

export function routeState(f: Pick<ReportFigures, "trips" | "seatFillPercent" | "peopleFoundNone">): RouteState {
  if (!f.trips) return "NO_TRIPS";
  if ((f.peopleFoundNone ?? 0) >= MANY || (f.seatFillPercent ?? 0) >= FULL) return "HIGH_DEMAND";
  return (f.seatFillPercent ?? 0) < EMPTY ? "LOW_FILL" : "HEALTHY";
}

/** The rows of the peak hours of a day that are running or still to come; `start` and `end` are instants. */
export function peakNow(rows: { start: string; end: string }[], now: number): { until: string } | { from: string } | null {
  const left = rows.filter((r) => Date.parse(r.end) > now);
  const running = left.filter((r) => Date.parse(r.start) <= now);
  if (running.length) return { until: running.map((r) => r.end).sort().at(-1)! };
  const next = left.map((r) => r.start).sort()[0];
  return next ? { from: next } : null;
}

// ---------- CSV ----------

/** RFC 4180. Spreadsheets run a text that starts like a formula, so it gets an apostrophe. */
export function csvCell(value: string | number | null | undefined): string {
  if (value == null) return "";
  if (typeof value === "number") return String(value);
  const text = /^[=+\-@\t\r]/.test(value) ? `'${value}` : value;
  return /[",\r\n]/.test(text) ? `"${text.replaceAll('"', '""')}"` : text;
}

const birr = (money: { amountMinor: number } | null | undefined) => (money ? (money.amountMinor / 100).toFixed(2) : null);

const COLUMNS: [string, (f: ReportFigures) => string | number | null | undefined][] = [
  ["trips", (f) => f.trips],
  ["trips_completed", (f) => f.tripsCompleted],
  ["trips_called_off", (f) => f.tripsCalledOff],
  ["passengers", (f) => f.passengers],
  ["joined_on_the_way", (f) => f.joinedOnTheWay],
  ["did_not_come", (f) => f.noShows],
  ["bookings_cancelled", (f) => f.bookingsCancelled],
  ["seats_offered", (f) => f.seatsOffered],
  ["seats_free", (f) => f.seatsFree],
  ["seats_filled_percent", (f) => f.seatFillPercent],
  ["on_time_percent", (f) => f.onTimePercent],
  ["fares_etb", (f) => birr(f.fares)],
  ["average_fare_etb", (f) => birr(f.averageFare)],
  ["commission_etb", (f) => birr(f.commission)],
  ["driver_earnings_etb", (f) => birr(f.driverEarnings)],
  ["people_looking", (f) => f.peopleLooking],
  ["people_found_none", (f) => f.peopleFoundNone],
];

/** One line per route and one for all of them, with a mark in front so that spreadsheets read it as UTF-8. */
export function reportCsv(report: Pick<RouteReport, "from" | "to" | "total" | "routes">): string {
  const line = (cells: (string | number | null | undefined)[]) => cells.map(csvCell).join(",") + "\r\n";
  const figures = (f: ReportFigures) => COLUMNS.map(([, of]) => of(f));
  return (
    "\uFEFF" +
    line(["from", "to", "route_code", "route_name", "direction", ...COLUMNS.map(([name]) => name)]) +
    report.routes.map((r) => line([report.from, report.to, r.code, r.nameEn, r.direction, ...figures(r.figures)])).join("") +
    line([report.from, report.to, "ALL", "", "", ...figures(report.total)])
  );
}
