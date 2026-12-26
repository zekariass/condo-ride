import "server-only";

/**
 * M7c rewards part of the dev mock (see server.ts), following API §2.9.12. Requests go through the approvals of m4.ts,
 * which call decideReward back: finance@ asks, approver@ decides, ops@ writes drafts and pauses.
 */
import { randomUUID } from "node:crypto";

import type { RawResponse } from "../api";
import type { FieldError } from "../api-types";
import type { ApprovalDetails, ApprovalType } from "../api-types-m4";
import type { GivenReward, RewardProgramme, RewardProgrammeDetail, RewardProgrammeInput } from "../api-types-m7c";
import { birr } from "../money";
import { addisDay } from "../payments";
import { audienceOf, BUDGET_MAX } from "../rewards";
import { askAboutReward, openAbout } from "./m4";
import type { Ctx, MockRoute } from "./m7";
import { empty, invalid, ok, problem } from "./util";

type Stored = Omit<RewardProgrammeDetail, "openRequests"> & { given: GivenReward[] };

const DAY = 24 * 60 * 60_000;
const PAGE = 25;
const NAMES = ["Mulugeta Tadesse", "Abebe Kebede", "Selam Assefa", "Dawit Girma", "Hana Bekele"];
const iso = (ms: number) => new Date(ms).toISOString();
const g = globalThis as unknown as { __condoAdminMockM7c?: Stored[] };

function programme(i: number, status: RewardProgramme["status"], budget: number, used: number, input: Omit<RewardProgrammeInput, "budget" | "peakOnly">, extra: Partial<RewardProgramme> = {}): RewardProgramme {
  const { routeIds, vehicleCategories, stackable, ...terms } = input;
  void routeIds;
  return {
    ...terms,
    id: `9c000000-0000-4000-8000-${String(i).padStart(12, "0")}`,
    audience: audienceOf(input.kind),
    status,
    outOfBudget: false,
    waitingForApproval: false,
    budget: birr(budget * 100),
    budgetUsed: birr(used * 100),
    peakOnly: false,
    stackable: stackable ?? true,
    routes: [],
    vehicleCategories: vehicleCategories ?? [],
    onTheWay: 0,
    rewarded: 0,
    version: 1,
    ...extra,
  };
}

function given(i: number, change: Partial<GivenReward>): GivenReward {
  return {
    id: randomUUID(),
    personId: randomUUID(),
    person: NAMES[i % NAMES.length],
    phoneMasked: `+251 911 •• 55 ${String(10 + i)}`,
    at: iso(Date.now() - (i + 1) * 0.7 * DAY),
    status: "PAID",
    takeBackRequested: false,
    ...change,
  };
}

function seed(routes: MockRoute[]): Stored[] {
  const now = Date.now();
  const day = (plus: number) => addisDay(now, plus);
  const refs = routes.slice(0, 2).map(({ id, code, nameEn, nameAm }) => ({ id, code, nameEn, nameAm }));
  const detail = (p: RewardProgramme, list: GivenReward[], waitingForBudget = 0): Stored => ({
    programme: p,
    createdBy: "Hanna Girma",
    approvedBy: p.status === "DRAFT" ? undefined : "Yonas Tefera",
    activatedAt: p.status === "DRAFT" ? undefined : iso(now - 25 * DAY),
    waitingForBudget,
    given: list,
  });
  const monday = day(-((new Date(now + 3 * 3_600_000).getUTCDay() + 6) % 7));
  const drivers = { metric: "COMPLETED_RIDES", period: "WEEKLY", minRiders: 1 } as const;
  return [
    detail(
      programme(1, "ACTIVE", 15_000, 9_000, { ...drivers, kind: "CASH_REWARD", nameEn: "Weekly commuter", nameAm: "የሳምንቱ ተጓዥ", startsOn: day(-25), endsOn: day(36), threshold: 20, amount: birr(30_000) }, { routes: refs, onTheWay: 41, rewarded: 30 }),
      Array.from({ length: 30 }, (_, i) => given(i, { amount: birr(30_000), periodStart: monday, status: i === 2 ? "TAKEN_BACK" : "PAID" })),
    ),
    detail(
      programme(2, "PAUSED", 3_000, 2_900, { ...drivers, kind: "COMMISSION_FREE_JOURNEY", nameEn: "On time in December", nameAm: "በሰዓቱ በታኅሣሥ", startsOn: day(-25), endsOn: day(5), metric: "ON_TIME_RIDES", period: "MONTHLY", threshold: 30, freeJourneys: 5, maxAmount: birr(6_000), validDays: 30 }, { outOfBudget: true, onTheWay: 12, rewarded: 5 }),
      Array.from({ length: 5 }, (_, i) => given(i, { freeJourneys: 5, journeysLeft: [5, 3, 0, 1, 2][i], periodStart: `${day(0).slice(0, 7)}-01`, status: (["ACTIVE", "ACTIVE", "USED", "EXPIRED", "ACTIVE"] as const)[i], expiresAt: iso(now + 20 * DAY) })),
      2,
    ),
    detail(programme(3, "DRAFT", 10_000, 0, { ...drivers, kind: "CASH_REWARD", nameEn: "Morning peak in Ayat", nameAm: "የአያት የጠዋት ሰዓት", startsOn: day(15), metric: "OCCUPIED_SEATS", period: "MONTHLY", threshold: 60, minRiders: 3, amount: birr(50_000), stackable: false }, { routes: refs.slice(0, 1), peakOnly: true, vehicleCategories: ["MINIVAN", "MINIBUS"] }), []),
    detail(
      programme(4, "ACTIVE", 20_000, 1_350, { kind: "REFERRAL", nameEn: "Bring a neighbour", nameAm: "ጎረቤትዎን ይጋብዙ", startsOn: day(-25), threshold: 1, amount: birr(5_000), friendAmount: birr(5_000), validDays: 60, perPersonCap: birr(50_000) }, { onTheWay: 9, rewarded: 27 }),
      Array.from({ length: 6 }, (_, i) => given(i, { amount: birr(5_000), source: i % 2 ? "WAS_INVITED" : "INVITED_SOMEBODY", status: "ACTIVE", expiresAt: iso(now + 50 * DAY) })),
    ),
    detail(programme(5, "ENDED", 5_000, 800, { kind: "CASHBACK", nameEn: "First weeks", nameAm: "የመጀመሪያዎቹ ሳምንታት", startsOn: day(-60), endsOn: day(-30), percent: 10, maxAmount: birr(5_000) }, { rewarded: 64 }), [given(3, { amount: birr(600), source: "CASHBACK", status: "ACTIVE" })]),
  ];
}

const all = (routes: MockRoute[] = []) => (g.__condoAdminMockM7c ??= seed(routes));
const conflict = (detail: string) => problem(409, "INVALID_STATE", { detail });
const STATE = "This is not possible in the current state of the programme.";

function view({ given: list, ...x }: Stored): RewardProgrammeDetail {
  void list;
  const openRequests = openAbout(x.programme.id);
  return { ...x, programme: { ...x.programme, waitingForApproval: openRequests.includes("REWARD_START") }, openRequests };
}

/** Carries out what an approver agreed to, or says why it cannot be done any more. */
export function decideReward(type: ApprovalType, targetId: string, details: ApprovalDetails, approvedBy?: string): RawResponse | null {
  const one = all().find((x) => x.programme.id === details.programmeId);
  if (!one) return problem(404, "NOT_FOUND");
  const p = one.programme;
  if (type === "REWARD_START") {
    if (p.status !== "DRAFT") return conflict("The programme has changed since this request was made. Reject it and ask again.");
    Object.assign(p, { status: "ACTIVE", version: p.version + 1 });
    Object.assign(one, { approvedBy, activatedAt: iso(Date.now()) });
  } else if (type === "REWARD_BUDGET") {
    if (p.status === "ENDED") return conflict("The programme has changed since this request was made. Reject it and ask again.");
    Object.assign(p, { budget: details.amount!, version: p.version + 1 });
    if (p.outOfBudget) {
      Object.assign(p, { status: "ACTIVE", outOfBudget: false });
      one.waitingForBudget = 0;
    }
  } else {
    const x = one.given.find((y) => y.id === targetId)!;
    if (x.status !== "PAID" && x.status !== "ACTIVE") return conflict("This was already used, has expired, or was taken back.");
    p.budgetUsed = birr(p.budgetUsed.amountMinor - (x.amount?.amountMinor ?? (x.journeysLeft ?? 0) * p.maxAmount!.amountMinor));
    x.status = "TAKEN_BACK";
  }
  return null;
}

export function handleM7c({ method, p, q, b, me, routes }: Ctx, key?: string): RawResponse | null {
  if (!p.startsWith("/rewards/")) return null;
  const has = (...roles: string[]) => me.roles.some((r) => roles.includes(r.role));
  if (!has("FINANCE_OFFICER", "FINANCE_APPROVER", "OPERATIONS_MANAGER")) return problem(403, "FORBIDDEN");
  const list = all(routes);
  const body = (b ?? {}) as Record<string, unknown>;
  const get = method === "GET";
  const manage = has("FINANCE_OFFICER", "OPERATIONS_MANAGER");
  const officer = has("FINANCE_OFFICER");
  if (p === "/rewards/summary") return ok({ month: addisDay(Date.now()).slice(0, 7), commission: birr(4_820_000), driverRewards: birr(690_000), passengerCredit: birr(215_000), left: birr(3_915_000) });

  const terms = (errors: FieldError[]): Partial<RewardProgramme> => {
    const input = body as unknown as RewardProgrammeInput;
    if (!input.nameEn?.trim()) errors.push({ field: "nameEn", message: "must not be blank" });
    if (!input.nameAm?.trim()) errors.push({ field: "nameAm", message: "must not be blank" });
    const { routeIds, stackable, vehicleCategories, ...rest } = input;
    return {
      ...rest,
      audience: audienceOf(input.kind),
      stackable: stackable ?? true,
      vehicleCategories: vehicleCategories ?? [],
      routes: routes.filter((r) => routeIds?.includes(r.id)).map(({ id, code, nameEn, nameAm }) => ({ id, code, nameEn, nameAm })),
    };
  };
  const reason = String(body.reason ?? "").trim();
  const short = () => invalid([{ field: "reason", message: "must have at least 5 characters" }]);

  if (p === "/rewards/programmes") {
    if (get) return ok(list.map((x) => view(x).programme).filter((x) => x.audience === q.get("audience")));
    if (!manage) return problem(403, "FORBIDDEN");
    if (!key) return problem(400, "IDEMPOTENCY_KEY_REQUIRED");
    const errors: FieldError[] = [];
    const t = terms(errors);
    if (errors.length) return invalid(errors);
    const one: Stored = { programme: { ...programme(0, "DRAFT", 0, 0, t as RewardProgrammeInput), ...t, id: randomUUID() } as RewardProgramme, createdBy: me.fullName, waitingForBudget: 0, given: [] };
    list.unshift(one);
    return ok(view(one), 201);
  }

  const back = /^\/rewards\/given\/([^/]+)\/take-back-requests$/.exec(p);
  if (back) {
    const one = list.find((x) => x.given.some((y) => y.id === back[1]));
    if (!one) return problem(404, "NOT_FOUND");
    if (!officer) return problem(403, "FORBIDDEN");
    const x = one.given.find((y) => y.id === back[1])!;
    if (reason.length < 5) return short();
    if (x.status !== "PAID" && x.status !== "ACTIVE") return conflict("This was already used, has expired, or was taken back.");
    return askAboutReward(me, "REWARD_REVERSAL", { type: "REWARD_GIVEN", id: x.id, label: x.person }, { programmeId: one.programme.id, programmeKind: one.programme.kind, amount: x.amount, journeys: x.journeysLeft }, reason);
  }

  const [, id, action] = /^\/rewards\/programmes\/([^/]+)(?:\/(given|start-requests|budget-requests|pause|resume|end))?$/.exec(p) ?? [];
  const one = list.find((x) => x.programme.id === id);
  if (!one) return problem(404, "NOT_FOUND");
  const r = one.programme;
  if (get && action === "given") {
    const from = Number(q.get("cursor") ?? 0);
    const items = one.given.slice(from, from + PAGE).map((x) => ({ ...x, takeBackRequested: openAbout(x.id).length > 0 }));
    return ok({ items, nextCursor: from + PAGE < one.given.length ? String(from + PAGE) : undefined });
  }
  if (get) return ok(view(one));
  const waits = openAbout(r.id).includes("REWARD_START");
  if (action === "start-requests" || action === "budget-requests") {
    if (!officer) return problem(403, "FORBIDDEN");
    if (!key) return problem(400, "IDEMPOTENCY_KEY_REQUIRED");
    if (reason.length < 5) return short();
    const target = { type: "REWARD_PROGRAMME", id: r.id, label: r.nameEn } as const;
    const about = { programmeId: r.id, programmeKind: r.kind };
    if (action === "start-requests") return r.status !== "DRAFT" ? conflict(STATE) : body.version !== r.version ? problem(412, "PRECONDITION_FAILED") : askAboutReward(me, "REWARD_START", target, { ...about, amount: r.budget }, reason);
    const next = (body.budget as { amountMinor?: number } | undefined)?.amountMinor ?? 0;
    if (r.status !== "ACTIVE" && r.status !== "PAUSED") return conflict(STATE);
    if (next <= r.budget.amountMinor || next > BUDGET_MAX) return invalid([{ field: "budget", message: "must be more than now" }]);
    return askAboutReward(me, "REWARD_BUDGET", target, { ...about, amount: birr(next), previousAmount: r.budget }, reason);
  }
  if (!manage) return problem(403, "FORBIDDEN");
  if (method === "PUT" || method === "DELETE") {
    if (r.status !== "DRAFT") return conflict(STATE);
    if (waits) return conflict("Somebody has asked for approval of this draft. Withdraw the request first.");
    if (method === "DELETE") {
      list.splice(list.indexOf(one), 1);
      return empty(204);
    }
    if (Number(q.get("version")) !== r.version) return problem(412, "PRECONDITION_FAILED");
    const errors: FieldError[] = [];
    const t = terms(errors);
    if (errors.length) return invalid(errors);
    const { id: same, status, budgetUsed, onTheWay, rewarded, outOfBudget, waitingForApproval, version } = r;
    one.programme = { ...t, id: same, status, budgetUsed, onTheWay, rewarded, outOfBudget, waitingForApproval, version: version + 1 } as RewardProgramme;
    return ok(view(one));
  }
  if (reason.length < 5) return short();
  if (action === "pause" ? r.status !== "ACTIVE" : action === "resume" ? r.status !== "PAUSED" : r.status !== "ACTIVE" && r.status !== "PAUSED") return conflict(STATE);
  if (action === "resume" && r.outOfBudget) return conflict("The budget is not enough for one more reward. Ask for a higher budget.");
  Object.assign(r, { status: { pause: "PAUSED", resume: "ACTIVE", end: "ENDED" }[action!], version: r.version + 1 }, action === "end" ? { outOfBudget: false } : {});
  if (action === "end") one.endedAt = iso(Date.now());
  return ok(view(one));
}
