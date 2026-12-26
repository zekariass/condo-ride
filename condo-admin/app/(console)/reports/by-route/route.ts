import type { NextRequest } from "next/server";

import { getRouteReport } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { addisDay } from "@/lib/payments";
import { readFilters, reportCsv } from "@/lib/reports";

/** The report of A13 as a file: the same figures, from the same filters. The API checks the role. */
export async function GET(request: NextRequest) {
  const filters = readFilters(Object.fromEntries(request.nextUrl.searchParams), addisDay(Date.now()));
  const { data, error } = await attempt(() => getRouteReport(filters));
  if (!data) return new Response(error.friendly, { status: error.status || 502, headers: { "Content-Type": "text/plain; charset=utf-8" } });
  return new Response(reportCsv(data), {
    headers: {
      "Content-Type": "text/csv; charset=utf-8",
      "Content-Disposition": `attachment; filename="condo-ride-routes-${data.from}-${data.to}.csv"`,
      "Cache-Control": "private, no-store",
    },
  });
}
