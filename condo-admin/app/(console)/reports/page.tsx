import type { Metadata } from "next";

import { ReportFilterBar } from "@/components/reports/filters";
import { RouteReport } from "@/components/reports/route-report";
import { ReportPage } from "@/components/reports/shell";
import { Card, ErrorState } from "@/components/ui";
import { getNow, getRouteReport, listCommunities } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { addisDay } from "@/lib/payments";
import { MOST_DAYS, rangeError, readFilters } from "@/lib/reports";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Reports" };

const r = t.reports;

/** A13 · Reports by route (Figma 109:77). */
export default function ReportsPage({ searchParams }: PageProps<"/reports">) {
  return (
    <ReportPage tab="routes">
      {async () => {
        const params = await searchParams;
        const today = addisDay(await getNow());
        const filters = readFilters(params, today);
        const wrong = rangeError(filters.from, filters.to, today, "REPORT");
        // Without the communities the report still works.
        const [communities, report] = await Promise.all([attempt(listCommunities), wrong ? null : attempt(() => getRouteReport(filters))]);
        return (
          <>
            <ReportFilterBar filters={filters} communities={communities.data} today={today} valid={!!report?.data} />
            {report?.data ? (
              <RouteReport report={report.data} />
            ) : (
              <Card>
                <ErrorState message={wrong === "long" ? r.range.long(MOST_DAYS.REPORT) : wrong ? r.range[wrong] : (report?.error?.friendly ?? t.dashboard.failed)} />
              </Card>
            )}
          </>
        );
      }}
    </ReportPage>
  );
}
