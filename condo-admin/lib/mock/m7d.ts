import "server-only";

/**
 * M7d dashboard and reports part of the dev mock (see server.ts), following API §2.9.13. The numbers are samples that
 * add up; PLATFORM_ADMIN, OPERATIONS_MANAGER and ANALYST read them.
 */
import { createHash, randomUUID } from "node:crypto";

import type { RawResponse } from "../api";
import type { RouteDetail } from "../api-types";
import type { ExportEntry, ExportKind, ExportRequest, HourSeats, Overview, ReportFigures, RouteReport, SeatsByHour } from "../api-types-m7d";
import { FINANCE_EXPORTS, TRANSPORT_EXPORTS } from "../api-types-m7d";
import { addisDayAhead } from "../peak-hours";
import { csvCell, dayCount, MOST_DAYS, rangeError } from "../reports";
import type { Account } from "./m2";
import { invalid, ok, problem } from "./util";

type MockRoute = Omit<RouteDetail, "stopCount">;
type Ctx = { method: string; p: string; q: URLSearchParams; b: unknown; me: Account; routes: MockRoute[] };

const birr = (n: number) => ({ amountMinor: Math.round(n * 100), currency: "ETB" });
const DAY = 86_400_000;

const g = globalThis as unknown as { __condoAdminMockM7d?: ExportEntry[] };
const made = () => (g.__condoAdminMockM7d ??= seed());

function seed(): ExportEntry[] {
  const entry = (daysAgo: number, kind: ExportKind, from: string, to: string, recipient: string, reason: string, lines: number, madeBy: string): ExportEntry => ({
    id: randomUUID(),
    kind,
    from,
    to,
    recipient,
    reason,
    lines,
    sha256: createHash("sha256").update(kind + from).digest("hex"),
    madeBy,
    madeAt: new Date(Date.now() - daysAgo * DAY).toISOString(),
  });
  return [
    entry(1, "TRIPS", "2026-12-01", "2026-12-24", "Transport Bureau", "Monthly report for the operator permit", 430, "Dawit Alemu"),
    entry(20, "DRIVER_EARNINGS", "2026-11-01", "2026-11-30", "Revenue office", "Request of 2 Dec", 38, "Liya Mengistu"),
    entry(30, "POSITIONS", "2026-11-24", "2026-11-24", "Ministry of Transport", "Inquiry into an accident", 9120, "Dawit Alemu"),
    ...Array.from({ length: 24 }, (_, i) => entry(40 + i * 30, "TRIPS", "2026-01-01", "2026-01-31", "Transport Bureau", `Monthly report ${24 - i}`, 300 + i, "Dawit Alemu")),
  ];
}

export function handleM7d({ method, p, q, b, me, routes }: Ctx): RawResponse | null {
  if (!p.startsWith("/reports/")) return null;
  const has = (...roles: string[]) => me.roles.some((r) => roles.includes(r.role));
  const now = Date.now();
  const today = addisDayAhead(now, 0);
  if (p === "/reports/exports") {
    const kinds = [...(has("PLATFORM_ADMIN", "OPERATIONS_MANAGER") ? TRANSPORT_EXPORTS : []), ...(has("FINANCE_OFFICER", "FINANCE_APPROVER") ? FINANCE_EXPORTS : [])];
    if (!kinds.length) return problem(403, "FORBIDDEN");
    if (method === "POST") return make(b as ExportRequest, kinds, today, me);
    const all = made().filter((x) => kinds.includes(x.kind));
    const start = Number(q.get("cursor") ?? 0);
    return ok({ items: all.slice(start, start + 20), nextCursor: start + 20 < all.length ? String(start + 20) : undefined });
  }
  if (method !== "GET") return problem(405, "METHOD_NOT_ALLOWED");
  if (!has("PLATFORM_ADMIN", "OPERATIONS_MANAGER", "ANALYST")) return problem(403, "FORBIDDEN");
  if (p === "/reports/overview")
    return ok({
      at: new Date(now).toISOString(),
      date: today,
      comparedWith: addisDayAhead(now, -7),
      now: { onTheWay: 5, seatsBooked: 1240, faresBooked: birr(52_300), seatFillPercent: 84, onTimePercent: 93 },
      before: { onTheWay: 3, seatsBooked: 1138, faresBooked: birr(47_100), seatFillPercent: 81, onTimePercent: 94 },
    } satisfies Overview);
  if (p === "/reports/hours") {
    const date = q.get("date") ?? today;
    if (date < addisDayAhead(now, -30) || date > addisDayAhead(now, 14)) return invalid([{ field: "date", message: "must be at most 30 days ago and 14 days ahead" }]);
    return ok({ date, hours: hours(date === today ? 1 : 0.4) } satisfies SeatsByHour);
  }
  if (p === "/reports/routes") return report(q, today, routes);
  return problem(404, "NOT_FOUND");
}

function hours(part: number): HourSeats[] {
  const taken = [12, 38, 96, 112, 60, 28, 19, 22, 25, 19, 28, 56, 102, 90, 44, 19, 9];
  const free = [6, 9, 5, 0, 8, 15, 12, 10, 13, 12, 11, 14, 4, 6, 13, 10, 6];
  return taken.map((n, i) => ({ hour: i + 5, trips: Math.ceil(((n + free[i]) * part) / 6), seatsTaken: Math.round(n * part), seatsFree: Math.round(free[i] + n * (1 - part) * 0.3), peak: [6, 7, 8, 17, 18].includes(i + 5) }));
}

/** Per route and day: trips, passengers, fare, seats filled, people looking. */
const SAMPLE = [
  { trips: 6, passengers: 36, fare: 104, fill: 84, looking: 9, none: 0.7, late: 0.05 },
  { trips: 5, passengers: 22, fare: 104, fill: 59, looking: 6, none: 0.1, late: 0.11 },
  { trips: 3, passengers: 14, fare: 96, fill: 78, looking: 8, none: 1.6, late: 0.08 },
];

function report(q: URLSearchParams, today: string, routes: MockRoute[]): RawResponse {
  const to = q.get("to") ?? today;
  const from = q.get("from") ?? `${to.slice(0, 7)}-01`;
  const wrong = rangeError(from, to, today, "REPORT");
  if (wrong) return invalid([{ field: wrong === "future" ? "to" : "from", message: "is not possible" }]);
  const days = dayCount(from, to);
  const part = (q.get("time") === "PEAK" ? 0.6 : q.get("time") === "OFF_PEAK" ? 0.4 : 1) * (q.get("vehicleCategory") === "MINIBUS" ? 0 : 1);
  // Searches older than this are gone.
  const known = from >= new Date(Date.parse(today) - 76 * DAY).toISOString().slice(0, 10);
  const shown = routes.filter((r) => r.status === "ACTIVE" && (!q.get("communityId") || r.originCommunityId === q.get("communityId"))).slice(0, SAMPLE.length);
  const rows = shown.map((r, i) => ({ route: r, s: SAMPLE[i] }));
  const figures = (of: typeof rows, scale: number): ReportFigures => {
    const sum = (value: (s: (typeof SAMPLE)[number]) => number) => Math.round(of.reduce((n, x) => n + value(x.s), 0) * scale * days * part);
    const trips = sum((s) => s.trips);
    const passengers = sum((s) => s.passengers);
    const fares = of.reduce((n, x) => n + Math.round(x.s.passengers * scale * days * part) * x.s.fare, 0);
    return {
      trips,
      tripsCompleted: trips,
      tripsCalledOff: Math.round(trips * 0.03),
      passengers,
      joinedOnTheWay: Math.round(passengers * 0.01),
      noShows: Math.round(passengers * 0.014),
      bookingsCancelled: Math.round(passengers * 0.036),
      seatsOffered: trips * 7,
      seatsFree: Math.max(0, trips * 7 - passengers),
      seatFillPercent: trips ? Math.round(of.reduce((n, x) => n + x.s.fill, 0) / of.length) : undefined,
      onTimePercent: trips ? 100 - Math.round((of.reduce((n, x) => n + x.s.late, 0) / of.length) * 100) : undefined,
      fares: birr(fares),
      averageFare: passengers ? birr(fares / passengers) : undefined,
      commission: birr(fares * 0.1),
      driverEarnings: birr(fares * 0.9),
      peopleLooking: known ? sum((s) => s.looking) : undefined,
      peopleFoundNone: known ? sum((s) => s.none) : undefined,
    };
  };
  // Fewer people travel at the weekend.
  const weight = (day: string) => [0.25, 1, 1.1, 1.15, 1.1, 1, 0.4][new Date(`${day}T00:00:00Z`).getUTCDay()];
  const total = figures(rows, 1);
  const before = new Date(Date.parse(from) - days * DAY).toISOString().slice(0, 10);
  return ok({
    from,
    to,
    beforeFrom: before,
    beforeTo: new Date(Date.parse(from) - DAY).toISOString().slice(0, 10),
    total,
    before: { ...figures(rows, 0.92), peopleLooking: undefined, peopleFoundNone: undefined },
    days: Array.from({ length: days }, (_, i) => {
      const date = new Date(Date.parse(from) + i * DAY).toISOString().slice(0, 10);
      return { date, trips: Math.round((total.trips / days) * weight(date)), passengers: Math.round((total.passengers / days) * weight(date)) };
    }),
    directions: (["OUTBOUND", "RETURN"] as const).map((direction) => ({ direction, figures: figures(rows.filter((x) => x.route.directionType === direction), 1) })),
    routes: rows.map((x) => ({ routeId: x.route.id, code: x.route.code, nameEn: x.route.nameEn, nameAm: x.route.nameAm, direction: x.route.directionType, figures: figures([x], 1) })).sort((a, z) => a.code.localeCompare(z.code)),
  } satisfies RouteReport);
}

function make(request: ExportRequest, kinds: ExportKind[], today: string, me: Account): RawResponse {
  if (!kinds.includes(request.kind)) return problem(403, "FORBIDDEN");
  const wrong = rangeError(request.from, request.to, today, request.kind);
  if (wrong) return invalid([{ field: wrong === "future" ? "to" : "from", message: `must be at most ${MOST_DAYS[request.kind]} days with the last one` }]);
  const missing = (["recipient", "reason"] as const).filter((field) => !request[field]?.trim());
  if (missing.length) return invalid(missing.map((field) => ({ field, message: "must not be blank" })));
  const lines = [
    ["trip_id", "route_code", "driver_name", "passengers"],
    ["1", "R-12", "Abel Tesfaye", 3],
    ["2", "R-12R", "Hana, Worku", 4],
  ];
  const text = "\uFEFF" + lines.map((cells) => cells.map(csvCell).join(",") + "\r\n").join("");
  made().unshift({
    id: randomUUID(),
    kind: request.kind,
    from: request.from,
    to: request.to,
    recipient: request.recipient.trim(),
    reason: request.reason.trim(),
    lines: 2,
    sha256: createHash("sha256").update(text).digest("hex"),
    madeBy: me.fullName,
    madeAt: new Date().toISOString(),
  });
  return {
    status: 200,
    body: {
      body: text,
      headers: { "Content-Type": "text/csv;charset=UTF-8", "Content-Disposition": `attachment; filename="condo-ride-${request.kind.toLowerCase().replace("_", "-")}-${request.from}-${request.to}.csv"` },
    },
  };
}
