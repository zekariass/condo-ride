import "server-only";

/**
 * M7a safety desk part of the dev mock (see server.ts), following API §2.9.10. One call waits, one is being handled by a
 * colleague, some are closed. PLATFORM_ADMIN, OPERATIONS_MANAGER and SAFETY_OFFICER only.
 */
import { randomUUID } from "node:crypto";

import type { RawResponse } from "../api";
import type { RouteDetail } from "../api-types";
import type { AdminRide } from "../api-types-m3c";
import { OUTCOMES, type Incident, type IncidentClosing, type IncidentEntry } from "../api-types-m7";
import type { Account } from "./m2";
import { invalid, ok, problem } from "./util";

export type MockRoute = Omit<RouteDetail, "stopCount">;
export type Ctx = { method: string; p: string; q: URLSearchParams; b: unknown; me: Account; routes: MockRoute[] };

const MIN = 60_000;
const iso = (ms: number) => new Date(ms).toISOString();

const g = globalThis as unknown as { __condoAdminMockM7?: Incident[] };

/** A ride that somebody talks about at `at`, when it was under way. */
export function sampleRide(i: number, route: MockRoute, at: number, over: boolean, driver: string): AdminRide {
  return {
    id: `7d000000-0000-4000-8000-9000000000${String(i).padStart(2, "0")}`,
    status: over ? "COMPLETED" : "IN_PROGRESS",
    route: { id: route.id, code: route.code, nameEn: route.nameEn, nameAm: route.nameAm, directionType: route.directionType },
    driver: { id: `7e000000-0000-4000-8000-00000000000${i % 5}`, firstName: driver },
    vehicle: { id: `7f000000-0000-4000-8000-00000000000${i % 3}`, categoryCode: "CAR", make: "Toyota", model: "Vitz", plate: "2 AA B45123" },
    departureAt: iso(at - 22 * MIN),
    arrivalAt: iso(at + 25 * MIN),
    startedAt: iso(at - 21 * MIN),
    ...(over ? { completedAt: iso(at + 27 * MIN) } : {}),
    seatsTotal: 4,
    seatsBooked: 3,
    departureCommitment: "GUARANTEED",
    enRouteBookingEnabled: true,
  };
}

function sample(i: number, route: MockRoute, called: number, change: (at: number) => Partial<Incident["incident"]>, name: string, role: "PASSENGER" | "DRIVER", notes: [IncidentEntry["type"], number, string, string?][] = []): Incident {
  const [first, second] = [route.locations[0], route.locations[route.locations.length - 1]];
  const raisedAt = Date.now() - called * MIN;
  const over = called > 120;
  const ride = sampleRide(i, route, raisedAt, over, role === "DRIVER" ? name.split(" ")[0] : "Abebe");
  const entry = (type: IncidentEntry["type"], after: number, by: string, note?: string): IncidentEntry => ({ id: randomUUID(), type, byStaff: !["RAISED", "CALLED_AGAIN", "SAFE"].includes(type), by, note, at: iso(raisedAt + after * MIN) });
  return {
    incident: { id: `9a000000-0000-4000-8000-0000000000${String(i).padStart(2, "0")}`, kind: "SOS", status: "OPEN", reporterRole: role, reporterName: name, ride, raisedAt: iso(raisedAt), ...change(raisedAt) },
    reporterPhoneMasked: "+251 911 •• 44 21",
    ...(over ? {} : { phoneLocation: { point: { lat: first.place.location.lat + 0.0021, lng: first.place.location.lng + 0.0013 }, accuracyM: 12, at: iso(Date.now()) } }),
    ...(over ? {} : { vehicle: { lat: first.place.location.lat + 0.002, lng: first.place.location.lng + 0.001, recordedAt: iso(Date.now()), stale: false } }),
    ...(role === "PASSENGER" ? { trip: { bookingId: randomUUID(), code: "CR-7K2M", status: over ? "COMPLETED" : "BOARDED", seats: 1, fromEn: first.place.nameEn, toEn: second.place.nameEn, pickupAt: iso(raisedAt - 20 * MIN), dropoffAt: iso(raisedAt + 20 * MIN) } } : {}),
    texts: role === "PASSENGER" ? [{ type: "CONTACT_SOS", contactName: "Mother", status: "SENT", sentAt: iso(raisedAt + 3_000) }, { type: "CONTACT_SOS", contactName: "Yonas", status: i === 1 ? "FAILED" : "SENT", ...(i === 1 ? {} : { sentAt: iso(raisedAt + 4_000) }) }] : [],
    entries: [entry("RAISED", 0, name), ...notes.map(([type, after, by, note]) => entry(type, after, by, note))],
    serverTime: iso(Date.now()),
  };
}

function seed(routes: MockRoute[]): Incident[] {
  const [a, b = a] = routes.filter((r) => r.locations.length > 1);
  if (!a) return [];
  const closed = (outcome: IncidentClosing["outcome"], by: string) => (at: number) => ({ status: "CLOSED" as const, handledBy: by, takenAt: iso(at + MIN), closedAt: iso(at + 30 * MIN), outcome });
  return [
    sample(1, a, 2, () => ({}), "Hana Bekele", "PASSENGER"),
    sample(2, b, 23, (at) => ({ status: "IN_PROGRESS", handledBy: "Sara Tilahun", takenAt: iso(at + MIN), safeAt: iso(at + 12 * MIN) }), "Dawit Girma", "DRIVER", [
      ["TAKEN", 1, "Sara Tilahun"],
      ["NOTE", 4, "Sara Tilahun", "Called Dawit. A tyre burst near the ring road, nobody is hurt. Passengers wait on the pavement."],
      ["SAFE", 12, "Dawit Girma"],
    ]),
    sample(3, a, 3 * 24 * 60, closed("AUTHORITIES", "Sara Tilahun"), "Meron Assefa", "PASSENGER", [["TAKEN", 1, "Sara Tilahun"], ["CLOSED", 30, "Sara Tilahun", "Police came to the stop. She went home with her brother."]]),
    sample(4, b, 9 * 24 * 60, closed("FALSE_ALARM", "Selam Tesfaye"), "", "PASSENGER", [["SAFE", 1, ""], ["TAKEN", 1, "Selam Tesfaye"], ["CLOSED", 30, "Selam Tesfaye", "Pressed by a child. Called back, everything is fine."]]),
  ];
}

const text = (b: unknown, field: string) => {
  const v = (b as Record<string, unknown> | null)?.[field];
  return typeof v === "string" && v.trim() && v.length <= 1000 ? v : null;
};

export function handleM7({ method, p, q, b, me, routes }: Ctx): RawResponse | null {
  if (p !== "/incidents" && !p.startsWith("/incidents/")) return null;
  if (!me.roles.some((r) => ["PLATFORM_ADMIN", "OPERATIONS_MANAGER", "SAFETY_OFFICER"].includes(r.role))) return problem(403, "FORBIDDEN");
  const all = (g.__condoAdminMockM7 ??= seed(routes));
  const waiting = all.filter((x) => x.incident.status === "OPEN");
  if (p === "/incidents/summary") {
    return ok({ open: waiting.length, inProgress: all.filter((x) => x.incident.status === "IN_PROGRESS").length, oldestOpenAt: waiting.map((x) => x.incident.raisedAt).sort()[0] });
  }
  if (p === "/incidents") {
    const closed = q.get("closed") === "true";
    return ok({ items: all.filter((x) => (x.incident.status === "CLOSED") === closed).map((x) => x.incident).sort((x, y) => y.raisedAt.localeCompare(x.raisedAt)) });
  }
  const [, id, action] = /^\/incidents\/([^/]+)(?:\/(contacts|chat|take|notes|close))?$/.exec(p) ?? [];
  const one = all.find((x) => x.incident.id === id);
  if (!one) return problem(404, "NOT_FOUND");
  const { incident } = one;
  const now = iso(Date.now());
  const add = (type: IncidentEntry["type"], note?: string) => one.entries.push({ id: randomUUID(), type, byStaff: true, by: me.fullName, note, at: now });
  if (method === "GET" && action === "contacts") {
    return ok({
      reporter: { name: incident.reporterName, phone: "+251911234421" },
      driver: { name: incident.ride.driver.firstName, phone: "+251911900001" },
      trustedContacts: one.texts.map((x, i) => ({ name: x.contactName, phone: `+25191190001${i}` })),
    });
  }
  if (method === "GET" && action === "chat") return ok([sampleChat(incident.reporterName, incident.ride.driver.firstName)]);
  if (method === "POST") {
    if (action === "notes") {
      const note = text(b, "note");
      if (!note) return invalid([{ field: "note", message: "Write what you did." }]);
      add("NOTE", note);
    } else {
      if (incident.status === "CLOSED") return problem(409, "INVALID_STATE", { detail: "This call is closed already." });
      if (action === "take") {
        Object.assign(incident, { status: "IN_PROGRESS", handledBy: me.fullName, takenAt: now });
        add("TAKEN");
      } else {
        const note = text(b, "note");
        const outcome = OUTCOMES.find((o) => o === (b as { outcome?: unknown } | null)?.outcome);
        if (!note || !outcome) return invalid([{ field: note ? "outcome" : "note", message: "Is missing." }]);
        if (incident.status === "OPEN") return problem(409, "INVALID_STATE", { detail: "Take the call first, so that everybody sees who is helping." });
        Object.assign(incident, { status: "CLOSED", closedAt: now, outcome });
        add("CLOSED", note);
      }
    }
  }
  return ok({ ...one, serverTime: now });
}

/** What two people wrote to each other on a trip. */
export const sampleChat = (passengerName: string, driverName: string) => ({
  bookingId: "b-chat",
  code: "CR-7KQ2M",
  passengerName: passengerName.split(" ")[0],
  driverName,
  messages: [
    { id: "c1", by: "PASSENGER", text: "I am at the stop, in front of the pharmacy.", at: iso(Date.now() - 50 * 60_000) },
    { id: "c2", by: "DRIVER", text: "I do not wait for you. Walk faster!", at: iso(Date.now() - 48 * 60_000) },
  ],
});
