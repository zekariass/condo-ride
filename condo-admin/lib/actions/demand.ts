"use server";

import { refresh } from "next/cache";

import { replacePeakHours } from "@/lib/admin-api";
import { toActionError } from "@/lib/api";
import type { ServiceWindow } from "@/lib/api-types";

import type { ActionResult } from "./routes";

/** A09b. `null` goes back to the usual peak hours. The API checks the times and writes the audit log. */
export async function savePeakHoursAction(routeId: string, windows: ServiceWindow[] | null): Promise<ActionResult> {
  try {
    await replacePeakHours(String(routeId), {
      windows: Array.isArray(windows) ? windows.map((w) => ({ weekday: Number(w.weekday), start: String(w.start), end: String(w.end) })) : null,
    });
  } catch (err) {
    return toActionError(err);
  }
  refresh();
  return { ok: true };
}
