import "server-only";

/**
 * M3 pricing part of the dev mock (see server.ts), following API §2.9.5:
 *
 * - FINANCE_OFFICER creates, changes and submits; FINANCE_APPROVER approves or returns, never something they created,
 *   edited or submitted (403); both and OPERATIONS_MANAGER read; everybody else gets 403.
 * - DRAFT → PENDING_APPROVAL → ACTIVE → RETIRED, and PENDING_APPROVAL → DRAFT with a reason. PUT needs a DRAFT and
 *   cannot change what it applies to.
 * - Approval starts the change at its effectiveFrom, or now when that is past, and ends the version in effect at that
 *   instant, which stays ACTIVE until then. A version already approved for later stays; the new one ends when it starts.
 * - Fare entries must be forward pairs of the route's current version that allow pickup and drop-off, without
 *   duplicates; missing pairs use the distance rule. Commission: ROUTE beats CATEGORY beats GLOBAL.
 *
 * Accounts (password dev-password, code 123456): finance@condoride.et (Finance officer), approver@condoride.et
 * (Finance approver), pricing@condoride.et (Operations manager and both finance roles, for the self-approval rule).
 */
import { randomUUID } from "node:crypto";

import type { RawResponse } from "../api";
import type { FieldError } from "../api-types";
import type { CommissionRule, DistanceRule, FareEntry, FarePrice, FareTable, Money, RuleBase } from "../api-types-m3a";
import { CATEGORY_CODES } from "../api-types-m3a";
import { birr } from "../money";
import { commissionOn, distanceFare, distanceTerms, inEffectAt, MAX_AMOUNT, MAX_LEAD_MS, MAX_STEP, newestFirst, nextAfter, pairKey, sameCommissionScope, sectionsOf, type RouteStop } from "../pricing";
import { accountById, type Account } from "./m2";
import { invalid, ok, problem } from "./util";

export type PricedRoute = {
  id: string;
  code: string;
  currentVersion?: { id: string } | null;
  locations: { seq: number; placeId: string; place: { nameEn: string }; offsetM: number; typicalOffsetS: number; pickupAllowed: boolean; dropoffAllowed: boolean }[];
};

type State = { tables: FareTable[]; distance: DistanceRule[]; commission: CommissionRule[]; /** Rule id → everybody who edited or submitted it. */ contributors: Map<string, Set<string>> };

const DAY = 86_400_000;
const iso = (ms: number) => new Date(ms).toISOString();
const FINANCE = "5a000000-0000-4000-8000-000000000011";
const APPROVER = "5a000000-0000-4000-8000-000000000012";
const PRICING = "5a000000-0000-4000-8000-000000000013";

const stopsOf = (r: PricedRoute): RouteStop[] => r.locations.map((l) => ({ ...l, nameEn: l.place.nameEn }));

function seed(routes: PricedRoute[]): State {
  const now = Date.now();
  const start = Date.parse("2026-12-01T06:00:00Z");
  const live = (id: string, version = 1): RuleBase => ({
    id,
    version,
    status: "ACTIVE",
    effectiveFrom: iso(start),
    createdById: FINANCE,
    submittedById: FINANCE,
    approvedByName: accountById(APPROVER)?.fullName,
    createdAt: iso(start - DAY),
  });
  const d = (b: RuleBase, categoryCode: string, [base, perKm, perMinute, min, max]: number[]): DistanceRule => ({
    ...b,
    categoryCode,
    base: birr(base),
    perKm: birr(perKm),
    perMinute: birr(perMinute),
    minFare: birr(min),
    maxFare: birr(max),
    roundingStepMinor: 100,
  });
  const table = (b: RuleBase, routeId: string, categoryCode: string, fares: Record<string, number>): FareTable => {
    const route = routes.find((r) => r.id === routeId)!;
    const entries = sectionsOf(stopsOf(route)).flatMap(({ from, to, key }): FareEntry[] =>
      fares[key] ? [{ fromPlaceId: from.placeId, fromNameEn: from.nameEn, toPlaceId: to.placeId, toNameEn: to.nameEn, farePerSeat: birr(fares[key]) }] : [],
    );
    return { ...b, routeId, routeCode: route.code, categoryCode, roundingStepMinor: 100, entries };
  };
  const r12 = {
    "p-ayat-gate2>p-ayat-square": 1500,
    "p-ayat-gate2>p-cmc-michael": 2500,
    "p-ayat-gate2>p-megenagna": 3500,
    "p-ayat-gate2>p-meskel": 4500,
    "p-ayat-square>p-cmc-michael": 2000,
    "p-ayat-square>p-megenagna": 3000,
    "p-ayat-square>p-meskel": 4000,
    "p-cmc-michael>p-meskel": 3000,
    "p-megenagna>p-meskel": 2500,
  };
  const pending = (id: string, version: number, by: string): RuleBase => ({ id, version, status: "PENDING_APPROVAL", createdById: by, submittedById: by, effectiveFrom: iso(now - DAY), createdAt: iso(now - DAY) });
  return {
    contributors: new Map(),
    distance: [
      d(live("dr-car-1"), "CAR", [500, 160, 20, 1000, 15000]),
      d(live("dr-minivan-1"), "MINIVAN", [500, 130, 15, 1000, 13000]),
      d(live("dr-minibus-1"), "MINIBUS", [500, 110, 13, 1000, 12000]),
      d({ ...pending("dr-minibus-2", 2, FINANCE), effectiveFrom: iso(now + 7 * DAY), changeNote: "Fuel price increase" }, "MINIBUS", [500, 130, 15, 1000, 12000]),
    ],
    commission: [
      { ...live("cr-global-1"), scopeType: "GLOBAL", rateBps: 1000 },
      {
        ...pending("cr-global-2", 2, FINANCE),
        status: "DRAFT",
        submittedById: undefined,
        returnReason: "Agree the new rate with operations first.",
        scopeType: "GLOBAL",
        rateBps: 1200,
      },
    ],
    tables: [
      table({ ...live("ft-r12-car-1"), status: "RETIRED", effectiveFrom: iso(start - 30 * DAY), effectiveTo: iso(start) }, "r-12", "CAR", { ...r12, "p-ayat-gate2>p-meskel": 4000 }),
      table(live("ft-r12-car-2", 2), "r-12", "CAR", r12),
      table({ ...pending("ft-r12-minibus-1", 1, FINANCE), changeNote: "First fixed fares for minibuses" }, "r-12", "MINIBUS", { "p-ayat-gate2>p-meskel": 3000, "p-ayat-gate2>p-megenagna": 2200 }),
      table(pending("ft-r12r-car-1", 1, PRICING), "r-12r", "CAR", { "p-meskel>p-ayat-gate2": 4500 }),
    ],
  };
}

const g = globalThis as unknown as { __condoAdminMockM3a?: State };

// ---------- helpers ----------

const has = (a: Account, ...roles: string[]) => a.roles.some((r) => roles.includes(r.role));
const forbidden = (detail: string) => problem(403, "FORBIDDEN", { detail });
const conflict = (detail: string) => problem(409, "INVALID_STATE", { detail });

const nameOf = (id: string | null | undefined) => (id ? accountById(id)?.fullName : undefined);
const view = <T extends RuleBase>(r: T): T => ({
  ...r,
  // A replaced version stays ACTIVE until its effectiveTo is reached.
  status: r.status === "ACTIVE" && r.effectiveTo && Date.parse(r.effectiveTo) <= Date.now() ? "RETIRED" : r.status,
  createdByName: nameOf(r.createdById),
  submittedByName: nameOf(r.submittedById),
});

/** `step`: a fare that staff type in must be payable as it is. */
function checkMoney(errors: FieldError[], field: string, value: unknown, min: number, step = 1): Money {
  const m = value as Money | undefined;
  if (!m || !Number.isSafeInteger(m.amountMinor)) errors.push({ field, message: "must be whole santim" });
  else if (m.currency !== "ETB") errors.push({ field, message: "must be in ETB" });
  else if (m.amountMinor < min || m.amountMinor > MAX_AMOUNT) errors.push({ field, message: `must be between ${min} and ${MAX_AMOUNT} santim` });
  else if (m.amountMinor % step !== 0) errors.push({ field, message: `must be a multiple of the rounding step (${step} santim)` });
  return m ?? birr(0);
}

function checkCommon(errors: FieldError[], b: Record<string, unknown>) {
  const now = Date.now();
  const from = b.effectiveFrom ? Date.parse(b.effectiveFrom as string) : now;
  if (from > now + MAX_LEAD_MS) errors.push({ field: "effectiveFrom", message: "must be within the next 366 days" });
  const note = b.changeNote as string | undefined;
  if (note != null && note.length > 500) errors.push({ field: "changeNote", message: "at most 500 characters" });
  return { effectiveFrom: iso(Math.max(now, from)), changeNote: note ?? undefined };
}

function checkStep(errors: FieldError[], b: Record<string, unknown>): number {
  const step = (b.roundingStepMinor ?? 100) as number;
  if (Number.isSafeInteger(step) && step >= 1 && step <= MAX_STEP) return step;
  errors.push({ field: "roundingStepMinor", message: `must be between 1 and ${MAX_STEP}` });
  return 1;
}

/** Shared life cycle of the three resources. `parse` validates a body into the resource's own members. */
function resource<T extends RuleBase>(
  me: Account,
  method: string,
  rest: string,
  b: Record<string, unknown>,
  list: T[],
  contributors: State["contributors"],
  scopeField: string,
  sameScope: (a: T, b: T) => boolean,
  parse: () => { errors: FieldError[] } | { value: Omit<T, keyof RuleBase> & Pick<RuleBase, "effectiveFrom" | "changeNote"> },
): RawResponse {
  const [id, action] = rest.split("/").filter(Boolean).map(decodeURIComponent);
  const write = method === "PUT" || (method === "POST" && (!id || action === "submit"));
  if (write && !has(me, "FINANCE_OFFICER")) return forbidden("Changing prices needs the Finance officer role.");
  if ((action === "approve" || action === "return") && !has(me, "FINANCE_APPROVER")) return forbidden("Deciding on prices needs the Finance approver role.");

  const contributed = (ruleId: string) => {
    if (!contributors.has(ruleId)) contributors.set(ruleId, new Set());
    contributors.get(ruleId)!.add(me.id);
  };
  const mine = (r: RuleBase) => r.createdById === me.id || r.submittedById === me.id || !!contributors.get(r.id)?.has(me.id);
  const own = () => forbidden("You created, edited or submitted this version. Another approver must decide on it.");

  if (method === "POST" && !id) {
    const parsed = parse();
    if ("errors" in parsed) return invalid(parsed.errors);
    const created = { ...parsed.value, id: randomUUID(), version: 0, status: "DRAFT", createdById: me.id, createdAt: iso(Date.now()) } as T;
    created.version = 1 + Math.max(0, ...list.filter((r) => sameScope(r, created)).map((r) => r.version));
    list.push(created);
    return ok(view(created), 201);
  }
  const index = list.findIndex((r) => r.id === id);
  if (index < 0) return problem(404, "NOT_FOUND");
  const rule = list[index];
  if (method === "GET" && !action) return ok(view(rule));
  if (method === "PUT" && !action) {
    if (rule.status !== "DRAFT") return conflict("Only a draft can be changed or submitted.");
    const parsed = parse();
    if ("errors" in parsed) return invalid(parsed.errors);
    if (!sameScope(parsed.value as T, rule)) return invalid([{ field: scopeField, message: "what a draft applies to cannot change; create a new draft" }]);
    contributed(rule.id);
    const { id: _id, version, status, returnReason, createdById, createdAt } = rule;
    void _id;
    list[index] = { ...parsed.value, id: rule.id, version, status, returnReason, createdById, createdAt } as T;
    return ok(view(list[index]));
  }
  if (method === "POST" && action === "submit") {
    if (rule.status !== "DRAFT") return conflict("Only a draft can be changed or submitted.");
    contributed(rule.id);
    Object.assign(rule, { status: "PENDING_APPROVAL", submittedById: me.id, returnReason: undefined });
    return ok(view(rule));
  }
  if (method === "POST" && action === "return") {
    if (rule.status !== "PENDING_APPROVAL") return conflict("Only a version waiting for approval can be approved or returned.");
    if (mine(rule)) return own();
    const reason = String(b.reason ?? "").trim();
    if (!reason || reason.length > 500) return invalid([{ field: "reason", message: "must be 1–500 characters" }]);
    Object.assign(rule, { status: "DRAFT", returnReason: reason, submittedById: undefined });
    return ok(view(rule));
  }
  if (method === "POST" && action === "approve") {
    if (rule.status !== "PENDING_APPROVAL") return conflict("Only a version waiting for approval can be approved or returned.");
    if (mine(rule)) return own();
    const now = Date.now();
    const from = Math.max(now, Date.parse(rule.effectiveFrom));
    const scope = list.filter((r) => r !== rule && sameScope(r, rule));
    const next = nextAfter(rule, scope, now);
    const replaced = inEffectAt(scope, from);
    if (replaced) Object.assign(replaced, { effectiveTo: iso(from), status: from <= now || Date.parse(replaced.effectiveFrom) === from ? "RETIRED" : "ACTIVE" });
    Object.assign(rule, { status: "ACTIVE", effectiveFrom: iso(from), effectiveTo: next?.effectiveFrom, approvedByName: me.fullName });
    return ok(view(rule));
  }
  return problem(404, "NOT_FOUND");
}

// ---------- dispatcher ----------

/** Pricing endpoints, or null when the path is not one of them. */
export function handleM3a(ctx: { method: string; p: string; q: URLSearchParams; b: Record<string, unknown>; me: Account; routes: PricedRoute[] }): RawResponse | null {
  const { method, p, q, b, me, routes } = ctx;
  const m = p.match(/^\/(fare-tables|distance-rules|commission-rules|fares)(\/.*)?$/);
  if (!m) return null;
  if (!has(me, "FINANCE_OFFICER", "FINANCE_APPROVER", "OPERATIONS_MANAGER")) return forbidden("Prices need a finance or operations role.");
  const state = (g.__condoAdminMockM3a ??= seed(routes));
  const rest = m[2] ?? "";
  const filter = <T extends RuleBase>(list: T[], keys: string[]) =>
    ok(newestFirst(list.map(view).filter((r) => keys.every((k) => !q.get(k) || (r as unknown as Record<string, unknown>)[k] === q.get(k)))));

  if (m[1] === "fares") return method === "POST" && rest === "/preview" ? preview(state, routes, b) : problem(404, "NOT_FOUND");

  if (m[1] === "fare-tables") {
    if (method === "GET" && !rest) return filter(state.tables, ["routeId", "categoryCode", "status"]);
    return resource<FareTable>(me, method, rest, b, state.tables, state.contributors, "routeId", (a, z) => a.routeId === z.routeId && a.categoryCode === z.categoryCode, () => {
      const errors: FieldError[] = [];
      const route = routes.find((r) => r.id === b.routeId);
      if (!route?.currentVersion) return { errors: [{ field: "routeId", message: "unknown route, or it has no stops yet" }] };
      if (!CATEGORY_CODES.includes(b.categoryCode as "CAR")) errors.push({ field: "categoryCode", message: "unknown vehicle category" });
      const allowed = new Map(sectionsOf(stopsOf(route)).map((x) => [x.key, x]));
      const seen = new Set<string>();
      const step = checkStep(errors, b);
      const entries = (Array.isArray(b.entries) ? (b.entries as FareEntry[]) : []).map((e, i): FareEntry => {
        const key = pairKey(e.fromPlaceId, e.toPlaceId);
        const pair = allowed.get(key);
        if (!pair) errors.push({ field: `entries[${i}]`, message: "is not a section passengers can book on the current route version" });
        else if (seen.has(key)) errors.push({ field: `entries[${i}]`, message: "repeated section" });
        seen.add(key);
        const farePerSeat = checkMoney(errors, `entries[${i}].farePerSeat`, e.farePerSeat, 1, step);
        return { fromPlaceId: e.fromPlaceId, fromNameEn: pair?.from.nameEn ?? "", toPlaceId: e.toPlaceId, toNameEn: pair?.to.nameEn ?? "", farePerSeat };
      });
      const value = { routeId: route.id, routeCode: route.code, categoryCode: String(b.categoryCode), roundingStepMinor: step, entries, ...checkCommon(errors, b) };
      return errors.length ? { errors } : { value };
    });
  }
  if (m[1] === "distance-rules") {
    if (method === "GET" && !rest) return filter(state.distance, ["categoryCode", "status"]);
    if (method === "GET") return problem(404, "NOT_FOUND"); // The API has no GET by id here.
    return resource<DistanceRule>(me, method, rest, b, state.distance, state.contributors, "categoryCode", (a, z) => a.categoryCode === z.categoryCode, () => {
      const errors: FieldError[] = [];
      if (!CATEGORY_CODES.includes(b.categoryCode as "CAR")) errors.push({ field: "categoryCode", message: "unknown vehicle category" });
      const step = checkStep(errors, b);
      const value = {
        categoryCode: String(b.categoryCode),
        base: checkMoney(errors, "base", b.base, 0),
        perKm: checkMoney(errors, "perKm", b.perKm, 0),
        perMinute: checkMoney(errors, "perMinute", b.perMinute, 0),
        minFare: checkMoney(errors, "minFare", b.minFare, 1, step),
        maxFare: checkMoney(errors, "maxFare", b.maxFare, 1, step),
        roundingStepMinor: step,
        ...checkCommon(errors, b),
      };
      if (value.minFare.amountMinor > value.maxFare.amountMinor) errors.push({ field: "maxFare", message: "must not be below minFare" });
      return errors.length ? { errors } : { value };
    });
  }
  if (method === "GET" && !rest) return filter(state.commission, []);
  if (method === "GET") return problem(404, "NOT_FOUND");
  return resource<CommissionRule>(me, method, rest, b, state.commission, state.contributors, "scopeRef", sameCommissionScope, () => {
    const errors: FieldError[] = [];
    const scopeType = b.scopeType as CommissionRule["scopeType"];
    const ref = b.scopeRef as string | undefined;
    if (!["GLOBAL", "CATEGORY", "ROUTE"].includes(scopeType)) errors.push({ field: "scopeType", message: "unknown scope" });
    if (scopeType === "GLOBAL" ? ref != null : scopeType === "CATEGORY" ? !CATEGORY_CODES.includes(ref as "CAR") : !routes.some((r) => r.id === ref))
      errors.push({ field: "scopeRef", message: "does not match the scope" });
    const rateBps = b.rateBps as number;
    if (!Number.isSafeInteger(rateBps) || rateBps < 0 || rateBps > 10_000) errors.push({ field: "rateBps", message: "must be between 0 and 10000" });
    const fixed = b.fixed == null ? undefined : checkMoney(errors, "fixed", b.fixed, 0);
    const value = { scopeType, scopeRef: ref, rateBps, fixed, ...checkCommon(errors, b) };
    return errors.length ? { errors } : { value };
  });
}

function preview(state: State, routes: PricedRoute[], b: Record<string, unknown>): RawResponse {
  const route = routes.find((r) => r.id === b.routeId);
  if (!route) return problem(404, "NOT_FOUND");
  if (!route.currentVersion) return conflict("The route has no stops yet.");
  const at = b.at ? Date.parse(String(b.at)) : Date.now();
  const category = String(b.categoryCode);
  const isDraft = (r: RuleBase | undefined) => r?.status === "DRAFT" || r?.status === "PENDING_APPROVAL";
  const draftTable = b.draftFareTableId ? state.tables.find((x) => x.id === b.draftFareTableId) : undefined;
  if (b.draftFareTableId && !(isDraft(draftTable) && draftTable!.routeId === route.id && draftTable!.categoryCode === category))
    return invalid([{ field: "draftFareTableId", message: "is not an open draft for this route and category" }]);
  const draftRule = b.draftDistanceRuleId ? state.distance.find((x) => x.id === b.draftDistanceRuleId) : undefined;
  if (b.draftDistanceRuleId && !(isDraft(draftRule) && draftRule!.categoryCode === category))
    return invalid([{ field: "draftDistanceRuleId", message: "is not an open draft for this category" }]);

  const table = draftTable ?? inEffectAt(state.tables.filter((x) => x.routeId === route.id && x.categoryCode === category), at);
  const rule = draftRule ?? inEffectAt(state.distance.filter((x) => x.categoryCode === category), at);
  const commission =
    inEffectAt(state.commission.filter((x) => x.scopeType === "ROUTE" && x.scopeRef === route.id), at) ??
    inEffectAt(state.commission.filter((x) => x.scopeType === "CATEGORY" && x.scopeRef === category), at) ??
    inEffectAt(state.commission.filter((x) => x.scopeType === "GLOBAL"), at);
  const fares = new Map(table?.entries.map((e) => [pairKey(e.fromPlaceId, e.toPlaceId), e.farePerSeat.amountMinor]));
  const loc = new Map(route.locations.map((l) => [l.placeId, l]));

  const price = (fare: number, lines: FarePrice["lines"]): FarePrice => {
    const cut = commissionOn(fare, commission!.rateBps, commission!.fixed?.amountMinor ?? 0);
    return { farePerSeat: birr(fare), commission: birr(cut), driverNet: birr(fare - cut), lines };
  };
  const line = (code: string, amount: number) => (amount ? [{ code, amount: birr(amount) }] : []);
  const sections = sectionsOf(stopsOf(route)).map(({ from, to, key }) => {
    const a = loc.get(from.placeId)!;
    const z = loc.get(to.placeId)!;
    const distanceM = z.offsetM - a.offsetM;
    const base = { fromPlaceId: from.placeId, fromNameEn: from.nameEn, toPlaceId: to.placeId, toNameEn: to.nameEn, distanceM };
    const fixed = fares.get(key);
    if (fixed !== undefined && commission) {
      return { ...base, source: "FARE_TABLE", price: price(fixed, line("FIXED_FARE", fixed)) };
    }
    if (!rule || !commission) return null;
    const durationS = z.typicalOffsetS - a.typicalOffsetS;
    const fare = distanceFare(distanceTerms(rule), distanceM, durationS);
    const parts = [rule.base.amountMinor, Math.floor((rule.perKm.amountMinor * distanceM) / 1000), Math.floor((rule.perMinute.amountMinor * durationS) / 60)];
    const sum = parts[0] + parts[1] + parts[2];
    const lifted = Math.max(0, rule.minFare.amountMinor - sum);
    const cut = Math.min(0, rule.maxFare.amountMinor - sum - lifted);
    const lines = [
      ...line("BASE", parts[0]),
      ...line("DISTANCE", parts[1]),
      ...line("TIME", parts[2]),
      ...line("MINIMUM_FARE", lifted),
      ...line("MAXIMUM_FARE", cut),
      ...line("ROUNDING", fare - sum - lifted - cut),
    ];
    return { ...base, source: "DISTANCE_RULE", price: price(fare, lines) };
  });
  if (sections.some((s) => s === null)) return problem(409, "FARE_NOT_AVAILABLE", { detail: "There is no fare for this trip at that time yet." });
  const first = route.locations[0].placeId;
  const last = route.locations[route.locations.length - 1].placeId;
  const full = sections.find((s) => s!.fromPlaceId === first && s!.toPlaceId === last)!;
  return ok({ routeVersionId: route.currentVersion.id, fullRoute: full.price, sections });
}
