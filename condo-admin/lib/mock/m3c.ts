import "server-only";

/**
 * M3c rides part of the dev mock (see server.ts), following API §2.9.6: PLATFORM_ADMIN and OPERATIONS_MANAGER read,
 * everybody else gets 403. The rides are laid out around the current time on the seeded routes: some on their way
 * (the vehicle moves with the clock), one of each kind of attention, one ready to depart, and enough past and coming
 * rides to page through.
 */
import type { RawResponse } from "../api";
import type { RouteDetail } from "../api-types";
import type { AdminRide, LiveRide, LiveRides, RidePage, RideStatus } from "../api-types-m3c";
import type { Account } from "./m2";
import { ok, problem } from "./util";

type MockRoute = Omit<RouteDetail, "stopCount">;

const MIN = 60_000;
const iso = (ms: number) => new Date(ms).toISOString();

const PEOPLE = ["Abebe", "Marta", "Yonas", "Sara", "Kebede"];
const VEHICLES = [
  { categoryCode: "CAR", make: "Toyota", model: "Vitz", plate: "2 AA A12345" },
  { categoryCode: "MINIVAN", make: "Toyota", model: "Noah", plate: "3 AA B45678" },
  { categoryCode: "MINIBUS", make: "Toyota", model: "HiAce", plate: "3 AA C90123" },
];
const SEATS = [4, 6, 11];

/** Minutes from the planned departure to now, and what the ride is doing. */
const RUNNING: { status: RideStatus; departed: number; late?: number; attention?: LiveRide["attention"]; silent?: boolean }[] = [
  { status: "IN_PROGRESS", departed: 12 },
  { status: "IN_PROGRESS", departed: 20, late: 9 },
  { status: "IN_PROGRESS", departed: 15, attention: "STALE_POSITION" },
  { status: "IN_PROGRESS", departed: 260, attention: "OVERDUE" },
  { status: "READY_TO_DEPART", departed: 14, attention: "LATE_START", silent: true },
  { status: "READY_TO_DEPART", departed: -10, silent: true },
];

const ENDED: RideStatus[] = ["COMPLETED", "COMPLETED", "CANCELLED", "COMPLETED", "NOT_OPERATED"];

const g = globalThis as unknown as { __condoAdminMockM3c?: number };

function ride(i: number, route: MockRoute, status: RideStatus, departure: number): AdminRide {
  const seatsTotal = SEATS[i % 3];
  const started = status === "IN_PROGRESS" || status === "COMPLETED";
  const arrival = departure + (route.currentVersion?.typicalDurationS ?? 2400) * 1000;
  return {
    id: `7d000000-0000-4000-8000-${String(i).padStart(12, "0")}`,
    status,
    route: { id: route.id, code: route.code, nameEn: route.nameEn, nameAm: route.nameAm, directionType: route.directionType },
    driver: { id: `7e000000-0000-4000-8000-${String(i % 5).padStart(12, "0")}`, firstName: PEOPLE[i % 5] },
    vehicle: { id: `7f000000-0000-4000-8000-${String(i % 3).padStart(12, "0")}`, ...VEHICLES[i % 3] },
    departureAt: iso(departure),
    arrivalAt: iso(arrival),
    ...(started ? { startedAt: iso(departure + 2 * MIN) } : {}),
    ...(status === "COMPLETED" ? { completedAt: iso(arrival + 4 * MIN) } : {}),
    seatsTotal,
    seatsBooked: status === "NOT_OPERATED" ? 0 : (i * 2) % (seatsTotal + 1),
    departureCommitment: i % 4 === 3 ? "CONDITIONAL" : "GUARANTEED",
    enRouteBookingEnabled: i % 2 === 0,
  };
}

function live(route: MockRoute, view: AdminRide, plan: (typeof RUNNING)[number], now: number): LiveRide {
  const departure = Date.parse(view.departureAt);
  const stops = route.locations;
  const delay = (plan.late ?? 0) * MIN;
  const at = (n: number) => departure + stops[n].typicalOffsetS * 1000;
  const running = view.status === "IN_PROGRESS";
  const ahead = running ? stops.findIndex((_, n) => at(n) + delay > now) : 0;
  const next = ahead < 0 ? stops.length - 1 : ahead;
  const from = stops[Math.max(0, next - 1)].place.location;
  const to = stops[next].place.location;
  const leg = next === 0 ? 1 : at(next) - at(next - 1);
  const share = ahead < 0 || next === 0 ? 1 : Math.min(1, Math.max(0, 1 - (at(next) + delay - now) / leg));
  const stale = plan.attention === "STALE_POSITION";
  return {
    ride: view,
    ...(plan.silent
      ? {}
      : {
          position: {
            lat: from.lat + (to.lat - from.lat) * share,
            lng: from.lng + (to.lng - from.lng) * share,
            recordedAt: iso(stale ? now - 7 * MIN : now - 4_000),
            stale,
          },
        }),
    nextStop: {
      seq: stops[next].seq,
      placeId: stops[next].placeId,
      nameEn: stops[next].place.nameEn,
      nameAm: stops[next].place.nameAm,
      location: to,
      plannedAt: iso(at(next)),
      eta: iso(Math.max(at(next) + delay, now + MIN)),
      approximate: stale || !running,
      passed: false,
    },
    delayMinutes: Math.max(0, Math.floor((Math.max(at(next) + delay, now + MIN) - at(next)) / MIN)),
    ...(plan.attention ? { attention: plan.attention } : {}),
  };
}

export function handleM3c(ctx: { method: string; p: string; q: URLSearchParams; me: Account; routes: MockRoute[] }): RawResponse | null {
  const { method, p, q, me, routes } = ctx;
  if (method !== "GET" || (p !== "/rides" && p !== "/rides/live")) return null;
  if (!me.roles.some((r) => r.role === "PLATFORM_ADMIN" || r.role === "OPERATIONS_MANAGER")) return problem(403, "FORBIDDEN");

  const now = Date.now();
  // Departures stay where they were at the first request, so the vehicles move and pages do not shift.
  const start = (g.__condoAdminMockM3c ??= now);
  const usable = routes.filter((r) => r.locations.length > 1);
  if (!usable.length) return ok(p === "/rides" ? { items: [] } : { items: [], serverTime: iso(now) });
  const routeOf = (i: number) => usable[i % usable.length];
  const running = RUNNING.map((plan, i) => ({ plan, view: ride(i, routeOf(i), plan.status, start - plan.departed * MIN) }));

  if (p === "/rides/live") {
    const items = running.map(({ plan, view }, i) => live(routeOf(i), view, plan, now)).sort((a, b) => a.ride.departureAt.localeCompare(b.ride.departureAt));
    return ok({ items, serverTime: iso(now) } satisfies LiveRides);
  }

  const all = [
    ...running.map((r) => r.view),
    ...Array.from({ length: 20 }, (_, i) => ride(100 + i, routeOf(i), "PUBLISHED", start + (i + 1) * 150 * MIN)),
    ...Array.from({ length: 40 }, (_, i) => ride(200 + i, routeOf(i), ENDED[i % ENDED.length], start - (i + 3) * 170 * MIN)),
  ]
    .filter((r) => !q.get("status") || r.status === q.get("status"))
    .filter((r) => !q.get("routeId") || r.route.id === q.get("routeId"))
    .filter((r) => !q.get("from") || r.departureAt >= q.get("from")!)
    .filter((r) => !q.get("to") || r.departureAt < q.get("to")!)
    .sort((a, b) => b.departureAt.localeCompare(a.departureAt));
  const limit = Number(q.get("limit")) || 20;
  const offset = Number(q.get("cursor")) || 0;
  const more = offset + limit < all.length;
  return ok({ items: all.slice(offset, offset + limit), ...(more ? { nextCursor: String(offset + limit) } : {}) } as RidePage);
}
