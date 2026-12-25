import type { Metadata } from "next";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { Card, Skeleton } from "@/components/ui";
import { DriverQueue } from "@/components/verification/driver-queue";
import { getDriverCounts, getMe, listDrivers } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { DRIVER_QUEUE_TABS, type DriverStatus } from "@/lib/api-types-m2";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Drivers" };

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

/** A02 · Driver approvals queue (Figma 28:2). */
export default function DriversPage({ searchParams }: PageProps<"/drivers">) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{t.drivers.title}</h1>
        <p className="text-[13px] text-muted">{t.drivers.subtitle}</p>
      </header>
      <Suspense fallback={<QueueSkeleton />}>
        <Queue searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function Queue({ searchParams }: { searchParams: PageProps<"/drivers">["searchParams"] }) {
  const [sp, me] = await Promise.all([searchParams, getMe()]);
  if (!can(me.roles, "verification.read")) return <NoAccess title={t.verification.noAccessTitle} body={t.verification.noAccessBody} />;
  const raw = one(sp.status);
  const tab = raw === "all" || DRIVER_QUEUE_TABS.includes(raw as (typeof DRIVER_QUEUE_TABS)[number]) ? raw! : "SUBMITTED";
  const query = one(sp.query)?.slice(0, 100) ?? "";
  const status = tab === "all" ? undefined : (tab as DriverStatus);
  const [counts, page] = await Promise.all([attempt(getDriverCounts), attempt(() => listDrivers({ status, query: query || undefined, limit: 25 }))]);
  return <DriverQueue tab={tab} query={query} counts={counts.data} initial={page.data} error={page.error?.friendly ?? null} />;
}

function QueueSkeleton() {
  return (
    <div className="flex flex-col gap-4" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-8 w-2/3" />
      <Card className="flex flex-col gap-2 p-4">
        {Array.from({ length: 8 }, (_, i) => (
          <Skeleton key={i} className="h-11" />
        ))}
      </Card>
    </div>
  );
}
