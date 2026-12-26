import type { Metadata } from "next";

import { AuditFilterBar } from "@/components/settings/audit-filters";
import { AuditTable } from "@/components/settings/audit-table";
import { SettingsPage } from "@/components/settings/shell";
import { Card, ErrorState } from "@/components/ui";
import { getNow, listAuditLog, listStaff } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { addisDay } from "@/lib/payments";
import { auditQuery, readAuditFilters } from "@/lib/settings";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Audit log" };

/** A14a · Settings, audit log (Figma 113:386). PLATFORM_ADMIN only. */
export default function AuditLogPage({ searchParams }: PageProps<"/settings/audit-log">) {
  return (
    <SettingsPage title={t.auditLog.title} subtitle={t.auditLog.subtitle} needs="audit.read">
      {async () => {
        const filters = readAuditFilters(await searchParams);
        const today = addisDay(await getNow());
        const wrong = !!filters.from && !!filters.to && filters.to < filters.from;
        // Without the names of the staff the log still works.
        const [staff, log] = await Promise.all([attempt(listStaff), wrong ? null : attempt(() => listAuditLog(filters))]);
        return (
          <div className="flex flex-col gap-4">
            <AuditFilterBar key={auditQuery(filters)} filters={filters} staff={staff.data} today={today} />
            {log?.data ? (
              <AuditTable key={`log ${auditQuery(filters)}`} log={log.data} filters={filters} />
            ) : (
              <Card>
                <ErrorState message={wrong ? t.reports.range.order : (log?.error?.friendly ?? t.errors.loadFailed)} />
              </Card>
            )}
          </div>
        );
      }}
    </SettingsPage>
  );
}
