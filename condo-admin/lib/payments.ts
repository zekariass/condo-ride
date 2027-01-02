/**
 * Pure rules of the payments screens, checked by lib/payments.test.mjs. They only shape what staff type and explain
 * what an approval would do: the API checks everything again. No imports at run time, so Node can load this file alone.
 */
import type { Approval, ApprovalStatus, CashState, EvidenceType } from "./api-types-m4";

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
/** Addis Ababa is UTC+3 all year. */
const ADDIS = 3 * HOUR;

/** One recorded transfer: ETB 1 to ETB 100,000. */
export const PAYMENT_MIN = 100;
export const PAYMENT_MAX = 10_000_000;
/** The limit on unpaid commission: ETB 100 to ETB 100,000. */
export const LIMIT_MIN = 10_000;
export const LIMIT_MAX = 10_000_000;
export const LIMIT_RIDES_MAX = 100;
export const REASON_MIN = 5;
export const REASON_MAX = 500;
export const PAID_DAYS_BACK = 60;
export const OVERRIDE_DAYS = 30;
export const EVIDENCE_MAX = 10 * 1024 * 1024;

const DATE = /^\d{4}-\d{2}-\d{2}$/;

/** A calendar date that exists: "2026-02-30" does not. */
export function isDay(day: string): boolean {
  if (!DATE.test(day)) return false;
  const ms = Date.parse(`${day}T00:00:00Z`);
  return !Number.isNaN(ms) && new Date(ms).toISOString().slice(0, 10) === day;
}

/** The calendar day in Addis Ababa at an instant, moved by whole days. */
export const addisDay = (ms: number, plusDays = 0): string => new Date(ms + ADDIS + plusDays * DAY).toISOString().slice(0, 10);

/** How many times the day in Addis Ababa has changed since. */
export const daysBetween = (from: number, to: number): number => Math.max(0, (Date.parse(addisDay(to)) - Date.parse(addisDay(from))) / DAY);

/** The last second of a day in Addis Ababa, so that showing the instant shows the same day. */
export const endOfAddisDay = (day: string): string => new Date(Date.parse(`${day}T23:59:59Z`) - ADDIS).toISOString();

/** The last day whose end is still within the 30 days an override may last. */
export const lastOverrideDay = (now: number): string => addisDay(now, OVERRIDE_DAYS - 1);

/** Transaction numbers are compared without spaces and in capitals, as the API stores them. */
export const normaliseReference = (text: string): string => text.replace(/\s+/g, "").toUpperCase();

/** What the API accepts, after {@link normaliseReference}. */
export const isReference = (reference: string): boolean => /^[A-Z0-9/._#-]{3,64}$/.test(reference);

/** "12" → 12; null for anything that is not a plain whole number from 1 to 100. */
export function parseRides(text: string): number | null {
  const m = /^\d{1,3}$/.exec(text.trim());
  const n = m ? Number(m[0]) : 0;
  return n >= 1 && n <= LIMIT_RIDES_MAX ? n : null;
}

/** What the first bytes say a file is. The name and the type the browser reports can say anything. */
export function sniffType(head: Uint8Array): EvidenceType | null {
  const starts = (...bytes: number[]) => bytes.every((b, i) => head[i] === b);
  if (starts(0xff, 0xd8, 0xff)) return "image/jpeg";
  if (starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)) return "image/png";
  if (starts(0x25, 0x50, 0x44, 0x46, 0x2d)) return "application/pdf";
  return null;
}

/** A request past its expiry stays PENDING until the hourly job closes it, but nobody can approve it any more. */
export const statusNow = (a: Pick<Approval, "status" | "expiresAt">, now: number): ApprovalStatus =>
  a.status === "PENDING" && Date.parse(a.expiresAt) <= now ? "EXPIRED" : a.status;

type Standing = { outstanding: number; unsettledRides: number; maxRides: number; maxOutstanding: number; state: CashState };

/**
 * What a payment would leave, oldest trip first (payments document §8.4). `open` are the amounts still owed per trip,
 * oldest first; it may be cut short, and then `cash` is null when the missing trips would decide it.
 */
export function afterPayment(p: Standing, open: number[], amount: number): { owed: number; prepaid: number; cash: "again" | "paused" | null } {
  const owed = Math.max(0, p.outstanding - amount);
  const prepaid = Math.max(0, amount - p.outstanding);
  if (p.state !== "RESTRICTED") return { owed, prepaid, cash: null };
  if (owed >= p.maxOutstanding) return { owed, prepaid, cash: "paused" };
  let left = amount;
  let rides = p.unsettledRides;
  let reached = false;
  for (const trip of open) {
    if (left < trip) {
      reached = true;
      break;
    }
    left -= trip;
    rides -= 1;
  }
  if (owed === 0 || rides < p.maxRides) return { owed, prepaid, cash: "again" };
  return { owed, prepaid, cash: reached ? "paused" : null };
}
