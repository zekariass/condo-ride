/**
 * Pure rules of the settings pages, checked by lib/settings.test.mjs. The API checks everything again. No imports at
 * run time, so Node can load this file alone.
 */
import type { DataBreach, DataBreachEntry, Rule } from "./api-types-m7f";

const HOUR_MS = 3_600_000;
const DAY_MS = 24 * HOUR_MS;

// ---------- Audit log ----------

/** What the filter offers; the API finds every action that starts with these words. */
export const AUDIT_FAMILIES = ["STAFF", "DRIVER", "VEHICLE", "GEO", "PRICING", "APPROVAL", "REFUND", "FINANCE_CHECKS", "REWARD", "EXPORT", "INCIDENT", "SUPPORT_CASE", "RULES", "DATA"] as const;
export type AuditFamily = (typeof AUDIT_FAMILIES)[number];

export type AuditFilters = { action?: AuditFamily; actorId?: string; targetId?: string; from?: string; to?: string };

const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const isDay = (text: string | undefined): text is string => !!text && /^\d{4}-\d{2}-\d{2}$/.test(text) && !Number.isNaN(Date.parse(text));

/** What the address asks for; what cannot be meant is left out. */
export function readAuditFilters(params: Record<string, string | string[] | undefined>): AuditFilters {
  const one = (name: string) => {
    const value = params[name];
    return (Array.isArray(value) ? value[0] : value)?.trim() || undefined;
  };
  const day = (name: string) => (isDay(one(name)) ? one(name) : undefined);
  const actorId = one("actorId");
  return {
    action: AUDIT_FAMILIES.find((family) => family === one("action")),
    actorId: actorId && UUID.test(actorId) ? actorId : undefined,
    targetId: one("targetId")?.slice(0, 64),
    from: day("from"),
    to: day("to"),
  };
}

export const auditQuery = (f: AuditFilters): string => new URLSearchParams(Object.entries(f).filter((e): e is [string, string] => !!e[1])).toString();

/** "GEO_ROUTE_PEAK_HOURS_REPLACED" → "Route peak hours replaced". Codes are the API's: a new one needs no change here. */
export function codeInWords(code: string): string {
  const words = code
    .replace(/^(GEO|PRICING)_/, "")
    .toLowerCase()
    .replaceAll("_", " ")
    .replace(/\bmfa\b/, "authenticator");
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** Any JSON as lines: { roles: [{ role: "ANALYST" }] } → [["roles.0.role", "ANALYST"]]. */
export function jsonLines(value: unknown, path = ""): [string, string][] {
  if (value === null || value === undefined) return path ? [[path, "—"]] : [];
  if (typeof value !== "object") return [[path, String(value)]];
  const members = Object.entries(value);
  if (!members.length) return path ? [[path, "—"]] : [];
  return members.flatMap(([name, member]) => jsonLines(member, path ? `${path}.${name}` : name));
}

// ---------- Rules ----------

/** A whole number within the limits, or null. */
export function wholeWithin(text: string, min: number, max: number): number | null {
  if (!/^\d{1,9}$/.test(text.trim())) return null;
  const n = Number(text.trim());
  return n >= min && n <= max ? n : null;
}

/** The two columns of the page; a rule that this version of the console does not know comes last. */
const COLUMNS = [
  ["cancellation", "waiting", "booking_times", "cash", "block_pickup"],
  ["joining", "ranking"],
];

export function inColumns(rules: Rule[]): [Rule[], Rule[]] {
  const [left, right] = COLUMNS.map((keys) => keys.flatMap((key) => rules.find((r) => r.key === key) ?? []));
  return [left, [...right, ...rules.filter((r) => !COLUMNS.flat().includes(r.key))]];
}

// ---------- Data protection ----------

/** Whole days from today until the day; negative when it is over. */
export const daysUntil = (day: string, today: string): number => Math.round((Date.parse(day) - Date.parse(today)) / DAY_MS);

/** Whole hours until the instant; negative when it is over. */
export const hoursUntil = (iso: string, now: number): number => {
  const hours = (Date.parse(iso) - now) / HOUR_MS;
  return hours < 0 ? Math.min(-1, Math.ceil(hours)) : Math.floor(hours);
};

/** Nine digits or more, also with spaces: a phone or ID number, which must not be written down here. */
export const hasLongNumber = (text: string): boolean => /\d(?: ?\d){8,}/.test(text);

export type Told = { how: "NOT_YET" | "TOLD" | "NOT_NEEDED"; at: string; why: string };
export type BreachForm = { knownSince: string; whatHappened: string; affected: string; measures: string; authority: Told; people: Told };

const TIMES = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/;

/** What is wrong or still missing, by field. `iso` turns what was typed into an instant. */
export function breachErrors(f: BreachForm, close: boolean, now: number, iso: (local: string) => string | null) {
  type Wrong = "needed" | "number" | "future" | "early" | "closing";
  const errors: Partial<Record<"knownSince" | "whatHappened" | "affected" | "measures" | "authority" | "people", Wrong>> = {};
  const known = TIMES.test(f.knownSince) ? iso(f.knownSince) : null;
  if (!known) errors.knownSince = "needed";
  else if (Date.parse(known) > now) errors.knownSince = "future";
  for (const field of ["whatHappened", "affected", "measures"] as const) {
    if (hasLongNumber(f[field])) errors[field] = "number";
    else if (!f[field].trim() && field !== "measures") errors[field] = "needed";
  }
  if (close && !f.measures.trim()) errors.measures = "closing";
  for (const who of ["authority", "people"] as const) {
    const { how, at, why } = f[who];
    const told = TIMES.test(at) ? iso(at) : null;
    if (how === "NOT_YET" && close) errors[who] = "closing";
    else if (how === "TOLD" && !told) errors[who] = "needed";
    else if (how === "TOLD" && told && Date.parse(told) > now) errors[who] = "future";
    else if (how === "TOLD" && told && known && told < known) errors[who] = "early";
    else if (how === "NOT_NEEDED" && !why.trim()) errors[who] = "needed";
    else if (how === "NOT_NEEDED" && hasLongNumber(why)) errors[who] = "number";
  }
  return errors;
}

/** Call only when {@link breachErrors} finds nothing. */
export function breachEntry(f: BreachForm, iso: (local: string) => string | null): DataBreachEntry {
  const at = (told: Told) => (told.how === "TOLD" ? (iso(told.at) ?? undefined) : undefined);
  const why = (told: Told) => (told.how === "NOT_NEEDED" ? told.why.trim() : undefined);
  return {
    knownSince: iso(f.knownSince) ?? "",
    whatHappened: f.whatHappened.trim(),
    affected: f.affected.trim(),
    measures: f.measures.trim() || undefined,
    authorityToldAt: at(f.authority),
    authorityNotTold: why(f.authority),
    peopleToldAt: at(f.people),
    peopleNotTold: why(f.people),
  };
}

export function breachForm(b: DataBreach | null, nowLocal: string, local: (iso: string) => string): BreachForm {
  const told = (at?: string | null, why?: string | null): Told => ({ how: at ? "TOLD" : why ? "NOT_NEEDED" : "NOT_YET", at: at ? local(at) : "", why: why ?? "" });
  return {
    knownSince: b ? local(b.knownSince) : nowLocal,
    whatHappened: b?.whatHappened ?? "",
    affected: b?.affected ?? "",
    measures: b?.measures ?? "",
    authority: told(b?.authorityToldAt, b?.authorityNotTold),
    people: told(b?.peopleToldAt, b?.peopleNotTold),
  };
}
