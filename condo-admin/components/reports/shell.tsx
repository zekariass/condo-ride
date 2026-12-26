import { redirect } from "next/navigation";
import { Suspense, type ReactNode } from "react";

import { NoAccess } from "@/components/role-gate";
import { Card, Skeleton } from "@/components/ui";
import { getMe } from "@/lib/admin-api";
import type { StaffRole } from "@/lib/api-types";
import { REPORT_PATHS, type ReportTab } from "@/lib/reports";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

import { ReportTabs } from "./report-tabs";

const r = t.reports;

const maySee = (roles: readonly StaffRole[] | undefined): ReportTab[] => [
  ...(can(roles, "reports.read") ? (["routes"] as const) : []),
  ...(can(roles, "exports.transport") || can(roles, "exports.earnings") ? (["exports"] as const) : []),
];

/** Title, tabs and role gate of the two A13 pages. */
export function ReportPage({ tab, children }: { tab: ReportTab; children: (roles: readonly StaffRole[]) => Promise<ReactNode> }) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{r.title}</h1>
        <p className="text-[13px] text-muted">{r.subtitle[tab]}</p>
      </header>
      <Suspense fallback={<ReportSkeleton />}>
        <Content tab={tab}>{children}</Content>
      </Suspense>
    </section>
  );
}

async function Content({ tab, children }: { tab: ReportTab; children: (roles: readonly StaffRole[]) => Promise<ReactNode> }) {
  const { roles } = await getMe();
  const tabs = maySee(roles);
  if (!tabs.length) return <NoAccess title={r.noAccessTitle} body={r.noAccessBody} />;
  // The menu leads to the first page; finance only has the other one.
  if (!tabs.includes(tab)) redirect(REPORT_PATHS[tabs[0]]);
  return (
    <div className="flex flex-col gap-4">
      {tabs.length > 1 ? <ReportTabs tabs={tabs} current={tab} /> : null}
      {await children(roles)}
    </div>
  );
}

function ReportSkeleton() {
  return (
    <div className="flex flex-col gap-4" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-8 w-1/3" />
      <div className="grid grid-cols-2 gap-3 xl:grid-cols-5">
        {Array.from({ length: 5 }, (_, i) => (
          <Skeleton key={i} className="h-24 rounded-card bg-white" />
        ))}
      </div>
      <Card className="flex flex-col gap-2 p-4">
        {Array.from({ length: 6 }, (_, i) => (
          <Skeleton key={i} className="h-11" />
        ))}
      </Card>
    </div>
  );
}
