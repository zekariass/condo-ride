import "server-only";

/** M7f settings part of the dev mock (see server.ts), following API §2.9.14–2.9.16. */
import { randomUUID } from "node:crypto";

import type { RawResponse } from "../api";
import type { FieldError } from "../api-types";
import type { AuditEntry, DataBreach, DataBreachChange, DataBreachEntry, DataRequest, DataRequestAnswer, NewDataRequest, Rule, RuleChange, RuleValue, RuleVersion } from "../api-types-m7f";
import { addisDayAhead } from "../peak-hours";
import { hasLongNumber } from "../settings";
import type { Account } from "./m2";
import { invalid, ok, problem } from "./util";

type Ctx = { method: string; p: string; q: URLSearchParams; b: unknown; me: Account };
type State = { rules: Rule[]; versions: Record<string, RuleVersion[]>; audit: AuditEntry[]; requests: DataRequest[]; breaches: DataBreach[] };

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const ago = (ms: number) => new Date(Date.now() - ms).toISOString();
const ADMIN = { id: "5a000000-0000-4000-8000-000000000001", name: "Selam Tesfaye" };
const AGENT = { id: "5a000000-0000-4000-8000-000000000015", name: "Bethlehem Worku" };
const OFFICER = { id: "5a000000-0000-4000-8000-000000000002", name: "Hanna Bekele" };

const g = globalThis as unknown as { __condoAdminMockM7f?: State };
const db = () => (g.__condoAdminMockM7f ??= seed());

function seed(): State {
  const value = (name: string, unit: RuleValue["unit"], usual: number, min: number, max: number, now = usual): RuleValue => ({ name, unit, usual, min, max, value: now });
  const changed = { version: 2, changedAt: ago(14 * DAY), changedBy: ADMIN, reason: "Kinder during the holidays" };
  const entry = (hours: number, action: string, targetType: string, targetId: string | undefined, rest: Partial<AuditEntry> = {}): AuditEntry => ({
    id: String(9_000 - hours),
    at: ago(hours * HOUR),
    actorType: "STAFF",
    actor: ADMIN,
    actorRole: "PLATFORM_ADMIN",
    action,
    targetType,
    targetId,
    ip: "196.188.10.24",
    correlationId: randomUUID().slice(0, 8),
    ...rest,
  });
  return {
    rules: [
      {
        key: "block_pickup",
        version: 1,
        values: [
          value("allowed", "SWITCH", 1, 0, 1),
          value("surchargeBirr", "BIRR", 10, 1, 100),
          value("maxDistanceMetres", "METRES", 500, 100, 1000),
          value("maxPerRide", "PICKUPS", 2, 1, 4),
          value("detourMinutes", "MINUTES", 4, 1, 15),
        ],
      },
      { key: "booking_times", version: 1, values: [value("cutoffMinutes", "MINUTES", 10, 0, 720)] },
      { key: "cancellation", ...changed, values: [value("freeUntilMinutes", "MINUTES", 60, 0, 60), value("feePercent", "PERCENT", 50, 0, 50, 30)] },
      { key: "cash", version: 1, values: [value("allowed", "SWITCH", 0, 0, 1)] },
      { key: "joining", version: 1, values: [value("allowed", "SWITCH", 1, 0, 1), value("driverResponseSeconds", "SECONDS", 120, 30, 300), value("minPickupLeadSeconds", "SECONDS", 180, 120, 1800)] },
      {
        key: "ranking",
        version: 3,
        values: [value("time", "POINTS", 25, 5, 100), ...(["originWalk", "destinationWalk", "fare", "reliability", "fill"] as const).map((name, i) => value(name, "POINTS", [15, 10, 15, 10, 10][i], 0, 100))],
      },
      { key: "waiting", version: 1, values: [value("CAR", "MINUTES", 3, 3, 15), value("MINIBUS", "MINUTES", 5, 5, 15), value("MINIVAN", "MINUTES", 3, 3, 15)] },
    ],
    versions: { cancellation: [{ ...changed, values: { freeUntilMinutes: 60, feePercent: 30 } }] },
    audit: [
      entry(1, "DRIVER_APPROVED", "DRIVER", randomUUID(), { actor: OFFICER, actorRole: "VERIFICATION_OFFICER", before: { status: "UNDER_REVIEW" }, after: { status: "APPROVED" } }),
      entry(4, "EXPORT_MADE", "EXPORT", randomUUID(), { reason: "Monthly report", after: { kind: "TRIPS", lines: 430 } }),
      entry(9, "VEHICLE_REGISTERED", "VEHICLE", randomUUID(), { actorType: "USER", actor: undefined, actorRole: undefined }),
      entry(12, "FINANCE_CHECKS_RUN", "FINANCE_CHECKS", randomUUID(), { actorType: "SYSTEM", actor: undefined, actorRole: undefined, ip: undefined, correlationId: undefined }),
      entry(14 * 24, "RULES_CHANGED", "RULES", "cancellation", { reason: changed.reason, before: { freeUntilMinutes: 60, feePercent: 50 }, after: { freeUntilMinutes: 60, feePercent: 30 } }),
      ...Array.from({ length: 45 }, (_, i) => entry(15 * 24 + i * 7, i % 3 ? "STAFF_SIGNED_IN" : "GEO_ROUTE_UPDATED", i % 3 ? "STAFF_SESSION" : "ROUTE", randomUUID())),
    ],
    requests: [
      { id: randomUUID(), kind: "DELETION", receivedOn: day(-28), dueOn: day(2), caseCode: "SC-7F2KD", summary: "Wants the account and all trips deleted", status: "OPEN", createdBy: AGENT, createdAt: ago(28 * DAY) },
      { id: randomUUID(), kind: "COPY", receivedOn: day(-6), dueOn: day(24), caseCode: "SC-91QDM", summary: "Wants to know what we keep about their trips", status: "OPEN", createdBy: AGENT, createdAt: ago(6 * DAY) },
      { id: randomUUID(), kind: "OBJECTION", receivedOn: day(-33), dueOn: day(-3), summary: "Does not want messages about new routes", status: "OPEN", createdBy: ADMIN, createdAt: ago(33 * DAY) },
      { id: randomUUID(), kind: "CORRECTION", receivedOn: day(-24), dueOn: day(6), caseCode: "SC-3HB8T", summary: "Name was written wrongly", status: "DONE", outcome: "Corrected on the same day", createdBy: AGENT, createdAt: ago(24 * DAY), closedBy: AGENT, closedAt: ago(24 * DAY - HOUR) },
    ],
    breaches: [
      { id: randomUUID(), knownSince: ago(19 * HOUR), tellBy: ago(-53 * HOUR), whatHappened: "Export file sent to the wrong address", affected: "Names and trips of 14 drivers", createdBy: ADMIN, createdAt: ago(18 * HOUR), version: 0 },
      {
        id: randomUUID(),
        knownSince: ago(53 * DAY),
        tellBy: ago(50 * DAY),
        whatHappened: "Lost phone of a staff member",
        affected: "No data was open on it",
        measures: "Signed out everywhere; the phone was erased",
        authorityToldAt: ago(52 * DAY),
        peopleNotTold: "Nobody's data was reached",
        createdBy: ADMIN,
        createdAt: ago(53 * DAY),
        closedBy: ADMIN,
        closedAt: ago(51 * DAY),
        version: 2,
      },
    ],
  };
}

const day = (ahead: number) => addisDayAhead(Date.now(), ahead);

function page<T>(all: T[], q: URLSearchParams) {
  const start = Number(q.get("cursor") ?? 0);
  return ok({ items: all.slice(start, start + 20), nextCursor: start + 20 < all.length ? String(start + 20) : undefined });
}

const changedMeanwhile = () => problem(409, "INVALID_STATE", { detail: "Somebody changed this in the meantime. Look at it again, then change it." });
const closed = () => problem(409, "INVALID_STATE", { detail: "This entry is closed." });
const numbers = (texts: Record<string, string | null | undefined>, prefix = ""): FieldError[] =>
  Object.entries(texts).flatMap(([field, text]) => (text && hasLongNumber(text) ? [{ field: prefix + field, message: "must not contain a phone or ID number" }] : []));

export function handleM7f({ method, p, q, b, me }: Ctx): RawResponse | null {
  const m = /^\/(rules|audit-logs|data-requests|data-breaches)(?:\/([^/]+))?(?:\/(versions|answer))?$/.exec(p);
  if (!m) return null;
  const [, area, key, more] = m;
  const has = (...roles: string[]) => me.roles.some((r) => roles.includes(r.role));
  const may = {
    rules: method === "GET" ? has("PLATFORM_ADMIN", "OPERATIONS_MANAGER") : has("PLATFORM_ADMIN"),
    "audit-logs": has("PLATFORM_ADMIN"),
    "data-requests": has("PLATFORM_ADMIN", "SUPPORT_AGENT"),
    "data-breaches": has("PLATFORM_ADMIN"),
  }[area];
  if (!may) return problem(403, "FORBIDDEN");
  const state = db();
  const by = { id: me.id, name: me.fullName };
  const now = new Date().toISOString();
  const audit = (action: string, targetType: string, targetId: string, rest: Partial<AuditEntry>) =>
    state.audit.unshift({ id: String(Date.now()), at: now, actorType: "STAFF", actor: by, actorRole: me.roles[0]?.role, action, targetType, targetId, ip: "127.0.0.1", correlationId: randomUUID().slice(0, 8), ...rest });

  if (area === "rules") {
    if (!key) return ok(state.rules);
    const rule = state.rules.find((r) => r.key === key);
    if (!rule) return problem(404, "NOT_FOUND");
    if (more === "versions") return ok(state.versions[key] ?? []);
    const body = b as RuleChange;
    if (body.version !== rule.version) return changedMeanwhile();
    const errors: FieldError[] = rule.values.flatMap(({ name, min, max }) => (body.values[name] >= min && body.values[name] <= max ? [] : [{ field: `values.${name}`, message: `must be a whole number between ${min} and ${max}` }]));
    if (errors.length) return invalid(errors);
    if (rule.values.every((v) => v.value === body.values[v.name])) return invalid([{ field: "values", message: "nothing is different" }]);
    const before = Object.fromEntries(rule.values.map((v) => [v.name, v.value]));
    Object.assign(rule, { version: rule.version + 1, changedAt: now, changedBy: by, reason: body.reason, values: rule.values.map((v) => ({ ...v, value: body.values[v.name] })) });
    (state.versions[key] ??= []).unshift({ version: rule.version, values: body.values, reason: body.reason, changedAt: now, changedBy: by });
    audit("RULES_CHANGED", "RULES", key, { before, after: body.values, reason: body.reason });
    return ok(rule);
  }

  if (area === "audit-logs") {
    const local = (iso: string) => new Date(Date.parse(iso) + 3 * HOUR).toISOString().slice(0, 10);
    const [action, actorId, targetId, from, to] = ["action", "actorId", "targetId", "from", "to"].map((name) => q.get(name));
    if (from && to && to < from) return invalid([{ field: "to", message: "must not be before from" }]);
    return page(
      state.audit.filter(
        (e) =>
          (!action || e.action === action || e.action.startsWith(`${action}_`)) &&
          (!actorId || e.actor?.id === actorId) &&
          (!targetId || e.targetId === targetId) &&
          (!from || local(e.at) >= from) &&
          (!to || local(e.at) <= to),
      ),
      q,
    );
  }

  if (area === "data-requests") {
    if (method === "GET") {
      const open = q.get("open") !== "false";
      const sorted = state.requests.filter((r) => (r.status === "OPEN") === open).sort((x, y) => (open ? 1 : -1) * x.receivedOn.localeCompare(y.receivedOn));
      return page(sorted, q);
    }
    if (!key) {
      const body = b as NewDataRequest;
      const errors = [...(body.receivedOn > day(0) ? [{ field: "receivedOn", message: "must be today or a day of the last year" }] : []), ...numbers({ summary: body.summary })];
      if (errors.length) return invalid(errors);
      const dueOn = new Date(Date.parse(body.receivedOn) + 30 * DAY).toISOString().slice(0, 10);
      const made: DataRequest = { ...body, id: randomUUID(), dueOn, status: "OPEN", createdBy: by, createdAt: now };
      state.requests.push(made);
      audit("DATA_REQUEST_ADDED", "DATA_REQUEST", made.id, { after: { kind: made.kind, receivedOn: made.receivedOn, status: "OPEN" } });
      return ok(made, 201);
    }
    const request = state.requests.find((r) => r.id === key);
    if (!request) return problem(404, "NOT_FOUND");
    if (request.status !== "OPEN") return closed();
    const body = b as DataRequestAnswer;
    const errors = numbers({ outcome: body.outcome });
    if (errors.length) return invalid(errors);
    Object.assign(request, body, { closedBy: by, closedAt: now });
    audit("DATA_REQUEST_CLOSED", "DATA_REQUEST", request.id, { before: { status: "OPEN" }, after: { status: body.status } });
    return ok(request);
  }

  if (method === "GET") return page([...state.breaches].sort((x, y) => y.knownSince.localeCompare(x.knownSince)), q);
  const fill = (e: DataBreachEntry) => ({ ...e, tellBy: new Date(Date.parse(e.knownSince) + 72 * HOUR).toISOString() });
  if (!key) {
    const made: DataBreach = { ...fill(b as DataBreachEntry), id: randomUUID(), createdBy: by, createdAt: now, version: 0 };
    state.breaches.push(made);
    audit("DATA_BREACH_ADDED", "DATA_BREACH", made.id, { after: b as AuditEntry["after"] });
    return ok(made, 201);
  }
  const breach = state.breaches.find((x) => x.id === key);
  if (!breach) return problem(404, "NOT_FOUND");
  if (breach.closedAt) return closed();
  const body = b as DataBreachChange;
  if (body.version !== breach.version) return changedMeanwhile();
  const { id, createdBy, createdAt } = breach;
  const after: DataBreach = { ...fill(body.entry), id, createdBy, createdAt, version: breach.version + 1, ...(body.close ? { closedBy: by, closedAt: now } : {}) };
  state.breaches[state.breaches.indexOf(breach)] = after;
  audit(body.close ? "DATA_BREACH_CLOSED" : "DATA_BREACH_CHANGED", "DATA_BREACH", id, { after: body.entry as AuditEntry["after"] });
  return ok(after);
}
