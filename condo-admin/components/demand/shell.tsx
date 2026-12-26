import { Suspense, type ReactNode } from "react";

import { NoAccess } from "@/components/role-gate";
import { Card, Skeleton } from "@/components/ui";
import { getMe } from "@/lib/admin-api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

import { DemandTabs, type DemandTab } from "./demand-tabs";

const d = t.demand;

/** Title, tabs and role gate of the three A09 pages. `manage`: may change peak hours. */
export function DemandPage({ tab, children }: { tab: DemandTab; children: (manage: boolean) => Promise<ReactNode> }) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{d.title}</h1>
        <p className="text-[13px] text-muted">{d.subtitle[tab]}</p>
      </header>
      <Suspense fallback={<DemandSkeleton />}>
        <Content tab={tab}>{children}</Content>
      </Suspense>
    </section>
  );
}

async function Content({ tab, children }: { tab: DemandTab; children: (manage: boolean) => Promise<ReactNode> }) {
  const { roles } = await getMe();
  if (!can(roles, "demand.read")) return <NoAccess title={d.noAccessTitle} body={d.noAccessBody} />;
  return (
    <div className="flex flex-col gap-4">
      <DemandTabs current={tab} />
      {await children(can(roles, "routes.manage"))}
    </div>
  );
}

function DemandSkeleton() {
  return (
    <div className="flex flex-col gap-4" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-8 w-1/2" />
      <Card className="flex flex-col gap-2 p-4">
        {Array.from({ length: 6 }, (_, i) => (
          <Skeleton key={i} className="h-11" />
        ))}
      </Card>
    </div>
  );
}
