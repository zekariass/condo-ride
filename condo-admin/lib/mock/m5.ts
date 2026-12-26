import "server-only";

/**
 * M5c peak hours and demand part of the dev mock (see server.ts), following API §2.9.9. The numbers are samples: R-12 lacks
 * seats in the morning and has enough in the evening. PLATFORM_ADMIN, OPERATIONS_MANAGER and ANALYST read,
 * only the first two change peak hours.
 */
import type { RawResponse } from "../api";
import type { FieldError, RouteDetail, ServiceWindow } from "../api-types";
import type { PeakDemandReport, PeakDemandRow, PeakHoursInput, RoutePeakHours, UnmetDemand } from "../api-types-m5";
import { addisDayAhead } from "../peak-hours";
import type { Account } from "./m2";
import { invalid, ok, problem } from "./util";

type MockRoute = Omit<RouteDetail, "stopCount">;
type Ctx = { method: string; p: string; q: URLSearchParams; b: unknown; me: Account; routes: MockRoute[] };

const g = globalThis as unknown as { __condoAdminMockM5?: Map<string, ServiceWindow[]> };
const own = () => (g.__condoAdminMockM5 ??= new Map([["r-12", [1, 2, 3, 4, 5].map((weekday) => ({ weekday, start: "06:30", end: "09:00" }))]]));

const USUAL: ServiceWindow[] = [1, 2, 3, 4, 5].flatMap((weekday) => [
  { weekday, start: "06:30", end: "09:00" },
  { weekday, start: "17:00", end: "19:30" },
]);

const hoursOf = (r: MockRoute): RoutePeakHours => ({
  id: r.id,
  code: r.code,
  nameEn: r.nameEn,
  nameAm: r.nameAm,
  directionType: r.directionType,
  status: r.status,
  own: own().has(r.id),
  windows: own().get(r.id) ?? USUAL,
});

const at = (day: string, time: string) => new Date(`${day}T${time}:00+03:00`).toISOString();

export function handleM5({ method, p, q, b, me, routes }: Ctx): RawResponse | null {
  const hours = p.match(/^\/routes\/([^/]+)\/peak-hours$/);
  if (!hours && p !== "/routes/peak-hours" && !p.startsWith("/demand/")) return null;
  const has = (...roles: string[]) => me.roles.some((r) => roles.includes(r.role));
  if (!has("PLATFORM_ADMIN", "OPERATIONS_MANAGER", ...(method === "GET" ? ["ANALYST"] : []))) return problem(403, "FORBIDDEN");

  if (p === "/routes/peak-hours" && method === "GET") return ok(routes.filter((r) => r.status !== "RETIRED").map(hoursOf).sort((a, z) => a.code.localeCompare(z.code)));
  if (hours && method === "PUT") {
    const route = routes.find((r) => r.id === decodeURIComponent(hours[1]));
    if (!route) return problem(404, "NOT_FOUND");
    const { windows } = b as PeakHoursInput;
    const errors: FieldError[] = (windows ?? []).flatMap((w, i) => (w.start < w.end ? [] : [{ field: `windows[${i}].end`, message: "must be after start" }]));
    if (errors.length) return invalid(errors);
    if (windows) own().set(route.id, [...windows].sort((a, z) => a.weekday - z.weekday || a.start.localeCompare(z.start)));
    else own().delete(route.id);
    return ok(hoursOf(route));
  }
  if (p === "/demand/peak" && method === "GET") return peak(q.get("date"), routes);
  if (p === "/demand/unmet" && method === "GET") return ok(unmet(routes));
  return problem(404, "NOT_FOUND");
}

const shown = ({ id, code, nameEn, nameAm, directionType }: MockRoute) => ({ id, code, nameEn, nameAm, directionType });

function peak(asked: string | null, routes: MockRoute[]): RawResponse {
  const now = Date.now();
  const date = asked ?? addisDayAhead(now, 0);
  if (date < addisDayAhead(now, -30) || date > addisDayAhead(now, 14)) return invalid([{ field: "date", message: "must be at most 30 days ago and 14 days ahead" }]);
  const row = (code: string, start: string, end: string, [peopleWaiting, seatsWanted, trips, seatsOffered, seatsFree]: number[]): PeakDemandRow[] =>
    routes
      .filter((r) => r.code === code && r.status === "ACTIVE")
      .map((r) => ({ route: shown(r), start: at(date, start), end: at(date, end), peopleWaiting, seatsWanted, trips, seatsOffered, seatsFree, seatsShort: Math.max(0, seatsWanted - seatsFree) }));
  // A Sunday is quiet.
  const quiet = new Date(`${date}T12:00:00Z`).getUTCDay() === 0;
  const items = quiet
    ? []
    : [...row("R-12", "06:30", "09:00", [21, 24, 5, 20, 6]), ...row("R-12R", "06:30", "09:00", [4, 4, 0, 0, 0]), ...row("R-12R", "17:00", "19:30", [9, 10, 6, 41, 14]), ...row("R-12", "17:00", "19:30", [0, 0, 0, 0, 0])];
  const sum = (of: (x: PeakDemandRow) => number) => items.reduce((n, x) => n + of(x), 0);
  return ok({
    date,
    peopleWaiting: Math.max(0, sum((x) => x.peopleWaiting) - (quiet ? 0 : 3)),
    seatsOffered: sum((x) => x.seatsOffered),
    seatsFree: sum((x) => x.seatsFree),
    trips: sum((x) => x.trips),
    shortWindows: items.filter((x) => x.seatsShort).length,
    items,
  } satisfies PeakDemandReport);
}

function unmet(routes: MockRoute[]): UnmetDemand {
  const end = (placeId: string, nameEn: string, nameAm: string) => ({ placeId, nameEn, nameAm });
  const ayat = end("p-ayat-gate2", "Ayat Gate 2", "አያት በር 2");
  const meskel = end("p-meskel", "Meskel Square", "መስቀል አደባባይ");
  return {
    alerts: [
      { origin: ayat, destination: end("p-kazanchis", "Kazanchis", "ካዛንቺስ"), people: 14, seats: 16, daysOfWeek: 0b0011111, windowStart: "07:00", windowEnd: "08:30", routes: [] },
      { origin: meskel, destination: ayat, people: 6, seats: 7, daysOfWeek: 0b0010101, windowStart: "20:00", windowEnd: "21:30", routes: routes.filter((r) => r.code === "R-12R").map(shown) },
    ],
    searches: [{ origin: end("p-lebu", "Lebu", "ለቡ"), destination: end("p-4kilo", "Arat Kilo", "አራት ኪሎ"), people: 8, lastSearchedAt: new Date(Date.now() - 5 * 3_600_000).toISOString() }],
  };
}
