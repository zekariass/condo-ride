"use server";

import { listExports } from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import type { ExportPage } from "@/lib/api-types-m7d";

/** The next files made. The API checks the role on every call. */
export async function listExportsAction(cursor: string): Promise<{ ok: true; data: ExportPage } | ActionError> {
  try {
    return { ok: true, data: await listExports(String(cursor)) };
  } catch (err) {
    return toActionError(err);
  }
}
