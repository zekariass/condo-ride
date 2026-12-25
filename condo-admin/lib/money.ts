import type { Money } from "./api-types-m3a";

/**
 * Money is integer santim everywhere (100 santim = 1 birr). These functions work on the digits of the text, never on
 * a fractional number, so "0.29" is exactly 29 and nothing is rounded silently.
 */

export const CURRENCY = "ETB";

/** Upper bound for one typed amount: 9,999,999.99 birr. */
const HUNDREDTHS = /^(\d{1,7}|\d{1,3}(?:,\d{3}){1,2})(?:\.(\d{1,2}))?$/;

/**
 * "45" → 4500, "45.5" → 4550, "1,250.05" → 125005. Null for anything else: a third decimal, a minus sign, or "45,50",
 * where the comma could mean either thousands or decimals.
 */
export function parseHundredths(text: string): number | null {
  const m = HUNDREDTHS.exec(text.trim());
  if (!m) return null;
  return Number(m[1].replace(/,/g, "")) * 100 + Number((m[2] ?? "").padEnd(2, "0"));
}

function split(minor: number): { sign: string; whole: number; rest: number } {
  const abs = Math.abs(minor);
  const rest = abs % 100;
  return { sign: minor < 0 ? "-" : "", whole: (abs - rest) / 100, rest };
}

const grouped = new Intl.NumberFormat("en-US");

/** 4500 → "45", 4550 → "45.50", 125000 → "1,250". */
export function formatMinor(minor: number): string {
  const { sign, whole, rest } = split(minor);
  return `${sign}${grouped.format(whole)}${rest ? `.${String(rest).padStart(2, "0")}` : ""}`;
}

/** Same without thousands separators, for input values. */
export function inputMinor(minor: number): string {
  const { sign, whole, rest } = split(minor);
  return `${sign}${whole}${rest ? `.${String(rest).padStart(2, "0")}` : ""}`;
}

/** "45 ETB". */
export const formatBirr = (minor: number): string => `${formatMinor(minor)} ${CURRENCY}`;

export const birr = (amountMinor: number): Money => ({ amountMinor, currency: CURRENCY });

/** Basis points as a percentage: 1000 → "10%", 1250 → "12.50%". */
export const formatBps = (bps: number): string => `${formatMinor(bps)}%`;
