import "server-only";

import { randomUUID } from "node:crypto";

import type { RawResponse } from "../api";
import type { FieldError, Problem } from "../api-types";

/** Drops null and undefined members, as the API's JSON does. */
export function compact(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(compact);
  if (value && typeof value === "object") {
    return Object.fromEntries(
      Object.entries(value)
        .filter(([, v]) => v !== null && v !== undefined)
        .map(([k, v]) => [k, compact(v)]),
    );
  }
  return value;
}
export const ok = (body: unknown, status = 200): RawResponse => ({ status, body: compact(body) });
export const empty = (status = 200): RawResponse => ({ status, body: undefined });
export const problem = (status: number, code: string, extra: Partial<Problem> = {}): RawResponse => ({
  status,
  body: { status, code, title: code, correlationId: "mock-" + randomUUID().slice(0, 8), ...extra } satisfies Problem,
});
export const invalid = (errors: FieldError[]) => problem(400, "VALIDATION_FAILED", { errors });
