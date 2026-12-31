import "server-only";

/**
 * M7b support desk part of the dev mock (see server.ts), following API §2.9.11: 3 wait, 2 are answered, 30 closed, so that there
 * is a second page. SUPPORT_AGENT sees the support topics, SAFETY_OFFICER the safety ones, managers and admins all.
 */
import { randomUUID } from "node:crypto";

import type { RawResponse } from "../api";
import { DESK_TOPICS, SUPPORT_OUTCOMES, type SupportCase, type SupportEntry, type SupportItem, type SupportTopic } from "../api-types-m7";
import { supportDesks } from "../roles";
import { sampleChat, sampleRide, type Ctx, type MockRoute } from "./m7";
import { empty, invalid, ok, problem } from "./util";

type Stored = Omit<SupportCase, "mine"> & { phone: string };

const MIN = 60_000;
const DAY = 24 * 60 * MIN;
const PAGE = 25;
const iso = (ms: number) => new Date(ms).toISOString();
const deskOf = (topic: SupportTopic) => (DESK_TOPICS.SAFETY.includes(topic) ? "SAFETY" : "SUPPORT");

const g = globalThis as unknown as { __condoAdminMockM7b?: Stored[] };

type Said = [type: SupportEntry["type"], ago: number, by: string, text?: string];

/** Whoever wrote the first line asked; everybody else is staff. */
function sample(i: number, topic: SupportTopic, role: SupportItem["reporterRole"], change: Partial<SupportItem>, said: Said[], route?: MockRoute): Stored {
  const now = Date.now();
  const [, asked, name] = said[0];
  const entries = said.map(([type, ago, by, text]): SupportEntry => ({ id: randomUUID(), type, byStaff: by !== name, by, text, at: iso(now - ago) }));
  const last = entries.filter((x) => x.type === "MESSAGE").at(-1)!;
  const ride = route ? sampleRide(20 + i, route, now - asked - 45 * MIN, true, role === "DRIVER" ? name.split(" ")[0] : "Mulugeta") : undefined;
  return {
    supportCase: { id: `9b000000-0000-4000-8000-${String(i).padStart(12, "0")}`, code: `SC-${["9TR4H", "7KQ2M", "M4W9T", "B2C3D", "X5Y6Z"][i - 1] ?? `Q${String(i).padStart(4, "2")}`}`, topic, desk: deskOf(topic), status: "OPEN", reporterRole: role, reporterName: name, createdAt: iso(now - asked), lastMessageAt: last.at, ...change },
    phone: `+2519112344${String(20 + i).padStart(2, "0")}`,
    reporterPhoneMasked: `+251 911 •• 44 ${String(20 + i).padStart(2, "0")}`,
    ride,
    trip: route && role === "PASSENGER" ? { bookingId: randomUUID(), code: "CR-7KQ2M", status: "COMPLETED", seats: 1, fromEn: route.locations[0].place.nameEn, toEn: route.locations[route.locations.length - 1].place.nameEn, pickupAt: ride!.departureAt, dropoffAt: ride!.arrivalAt } : undefined,
    entries,
  };
}

function seed(routes: MockRoute[]): Stored[] {
  const [a, b = a] = routes.filter((r) => r.locations.length > 1);
  const since = (ago: number) => ({ waitingSince: iso(Date.now() - ago) });
  return [
    sample(1, "HARASSMENT", "PASSENGER", since(42 * MIN), [["MESSAGE", 42 * MIN, "Hana Bekele", "A man in the back row kept touching my arm. I told him to stop and he laughed.\nHe got off at Megenagna."]], a),
    sample(2, "LOST_ITEM", "PASSENGER", { ...since(6 * MIN), assignedTo: "Bethlehem Worku" }, [
      ["MESSAGE", 25 * MIN, "Sara Lemma", "I left my black umbrella on the back seat."],
      ["TAKEN", 20 * MIN, "Bethlehem Worku"],
      ["NOTE", 12 * MIN, "Bethlehem Worku", "Called the driver, who has it and drives again tomorrow at 7:10."],
      ["MESSAGE", 8 * MIN, "Bethlehem Worku", "The driver has your umbrella and can bring it to Ayat tomorrow at 7:10."],
      ["MESSAGE", 6 * MIN, "Sara Lemma", "Thank you, I will be there. Should I call the driver?"],
    ], a),
    sample(3, "ACCOUNT", "DRIVER", since(3 * MIN), [["MESSAGE", 3 * MIN, "Mulugeta Tadesse", "ስልክ ቁጥሬን መቀየር እፈልጋለሁ። እንዴት ነው የሚቀየረው?"]]),
    sample(4, "PAYMENT", "PASSENGER", { status: "ANSWERED", assignedTo: "Bethlehem Worku" }, [["MESSAGE", 5 * 60 * MIN, "Dawit Girma", "I paid 60 birr but the receipt says 50."], ["MESSAGE", 4 * 60 * MIN, "Bethlehem Worku", "We ask the driver and write to you today."]], b),
    sample(5, "UNSAFE_DRIVING", "PASSENGER", { status: "ANSWERED", assignedTo: "Sara Tilahun" }, [["MESSAGE", 26 * 60 * MIN, "", "The driver was on the phone all the way."], ["MESSAGE", 25 * 60 * MIN, "Sara Tilahun", "Thank you for telling us. We talk to the driver before the next trip."]], b),
    ...Array.from({ length: 30 }, (_, i) =>
      sample(6 + i, i % 3 ? "TRIP" : "OTHER", "PASSENGER", { status: "CLOSED", assignedTo: "Bethlehem Worku", closedAt: iso(Date.now() - (i + 1) * DAY), outcome: SUPPORT_OUTCOMES[i % 3] }, [
        ["MESSAGE", (i + 2) * DAY, "Meron Assefa", "The driver did not stop at my stop."],
        ["MESSAGE", (i + 1.5) * DAY, "Bethlehem Worku", "We are sorry. We have talked to the driver."],
        ["CLOSED", (i + 1) * DAY, "Bethlehem Worku", "Driver warned."],
      ]),
    ),
  ];
}

const text = (b: unknown, field: string) => {
  const v = (b as Record<string, unknown> | null)?.[field];
  return typeof v === "string" && v.trim() && v.length <= 2000 ? v.trim() : null;
};

export function handleM7b({ method, p, q, b, me, routes }: Ctx): RawResponse | null {
  if (p !== "/support-cases" && !p.startsWith("/support-cases/")) return null;
  const desks = supportDesks(me.roles);
  if (!desks.length) return problem(403, "FORBIDDEN");
  const all = (g.__condoAdminMockM7b ??= seed(routes));
  const visible = all.filter((x) => desks.includes(x.supportCase.desk));
  if (p === "/support-cases/summary") {
    const waiting = visible.filter((x) => x.supportCase.status === "OPEN").map((x) => x.supportCase);
    return ok({ waiting: waiting.length, waitingForSafety: waiting.filter((x) => x.desk === "SAFETY").length, oldestWaitingSince: waiting.map((x) => x.waitingSince!).sort()[0] });
  }
  if (p === "/support-cases") {
    const typed = q.get("q")?.trim().toUpperCase();
    if (typed) {
      const digits = typed.replace(/\D/g, "");
      return ok({ items: visible.filter((x) => x.supportCase.code === typed || x.supportCase.code === `SC-${typed}` || (digits.length >= 4 && x.phone.endsWith(digits))).map((x) => x.supportCase) });
    }
    const status = q.get("status") ?? "OPEN";
    const items = visible
      .map((x) => x.supportCase)
      .filter((x) => x.status === status && (!q.get("desk") || x.desk === q.get("desk")) && (q.get("mine") !== "true" || x.assignedTo === me.fullName))
      .sort((x, y) => (status === "OPEN" ? x.waitingSince!.localeCompare(y.waitingSince!) : y.lastMessageAt.localeCompare(x.lastMessageAt)));
    const from = Number(q.get("cursor") ?? 0);
    return ok({ items: items.slice(from, from + PAGE), nextCursor: from + PAGE < items.length ? String(from + PAGE) : undefined });
  }
  const [, id, action] = /^\/support-cases\/([^/]+)(?:\/(contacts|chat|take|messages|notes|topic|close))?$/.exec(p) ?? [];
  const one = visible.find((x) => x.supportCase.id === id);
  if (!one) return problem(404, "NOT_FOUND");
  const { supportCase: item, phone, ...rest } = one;
  if (method === "GET" && action === "contacts") {
    return ok({ reporter: { name: item.reporterName, phone }, driver: one.trip ? { name: "Mulugeta Tadesse", phone: "+251911900001" } : undefined });
  }
  if (method === "GET" && action === "chat") return item.desk === "SAFETY" && one.ride ? ok([sampleChat(item.reporterName, one.ride.driver.firstName)]) : problem(404, "NOT_FOUND");
  if (method !== "GET") {
    const now = iso(Date.now());
    const add = (type: SupportEntry["type"], said?: string) => one.entries.push({ id: randomUUID(), type, byStaff: true, by: me.fullName, text: said, at: now });
    const written = text(b, action === "close" ? "note" : "text");
    if (["messages", "notes", "close"].includes(action) && !written) return invalid([{ field: action === "close" ? "note" : "text", message: "Is missing." }]);
    if (action !== "notes" && item.status === "CLOSED") return problem(409, "INVALID_STATE", { detail: "This request is closed." });
    if (action === "take" && item.assignedTo !== me.fullName) {
      item.assignedTo = me.fullName;
      add("TAKEN");
    } else if (action === "messages") {
      Object.assign(item, { status: "ANSWERED", waitingSince: undefined, lastMessageAt: now, assignedTo: item.assignedTo ?? me.fullName });
      add("MESSAGE", written!);
    } else if (action === "notes") {
      add("NOTE", written!);
    } else if (action === "topic") {
      const topic = [...DESK_TOPICS.SUPPORT, ...DESK_TOPICS.SAFETY].find((x) => x === (b as { topic?: unknown } | null)?.topic);
      if (!topic) return invalid([{ field: "topic", message: "Is missing." }]);
      if (deskOf(topic) !== item.desk) item.assignedTo = undefined;
      Object.assign(item, { topic, desk: deskOf(topic) });
      add("MOVED", topic);
      return empty(204);
    } else if (action === "close") {
      const outcome = SUPPORT_OUTCOMES.find((o) => o === (b as { outcome?: unknown } | null)?.outcome);
      if (!outcome) return invalid([{ field: "outcome", message: "Is missing." }]);
      Object.assign(item, { status: "CLOSED", waitingSince: undefined, closedAt: now, outcome, assignedTo: item.assignedTo ?? me.fullName });
      add("CLOSED", written!);
    }
  }
  return ok({ ...rest, supportCase: item, mine: item.assignedTo === me.fullName });
}
