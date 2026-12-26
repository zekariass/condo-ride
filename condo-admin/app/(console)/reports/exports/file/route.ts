import type { NextRequest } from "next/server";

import { makeExport } from "@/lib/admin-api";
import { toActionError } from "@/lib/api";
import type { ExportRequest } from "@/lib/api-types-m7d";

/**
 * Passes a file from the API on to the browser, which has no access token of its own. Each call makes a new file and a
 * new line in the list. Refusals come back as the error that a Server Action would return.
 */
export async function POST(request: NextRequest) {
  // The session cookie is strict already; this also refuses a form on another site of the same domain.
  if (request.headers.get("Sec-Fetch-Site") !== "same-origin") return new Response(null, { status: 403 });
  try {
    const { body, headers } = await makeExport((await request.json()) as ExportRequest);
    return new Response(body, { headers: { ...headers, "Cache-Control": "private, no-store" } });
  } catch (err) {
    return Response.json(toActionError(err), { status: 422 });
  }
}
