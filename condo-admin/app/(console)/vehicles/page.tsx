import type { Metadata } from "next";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { Card, Skeleton } from "@/components/ui";
import { VehicleList } from "@/components/verification/vehicle-list";
import { getMe, listVehicles } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { VEHICLE_STATUSES, type VehicleStatus } from "@/lib/api-types-m2";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Vehicles" };

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

/** A05 · Vehicles (Figma 61:64). */
export default function VehiclesPage({ searchParams }: PageProps<"/vehicles">) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{t.vehicles.title}</h1>
        <p className="text-[13px] text-muted">{t.vehicles.subtitle}</p>
      </header>
      <Suspense fallback={<ListSkeleton />}>
        <List searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function List({ searchParams }: { searchParams: PageProps<"/vehicles">["searchParams"] }) {
  const [sp, me] = await Promise.all([searchParams, getMe()]);
  if (!can(me.roles, "verification.read")) return <NoAccess title={t.verification.noAccessTitle} body={t.verification.noAccessBody} />;
  const raw = one(sp.status);
  const status = VEHICLE_STATUSES.includes(raw as VehicleStatus) ? (raw as VehicleStatus) : undefined;
  const query = one(sp.query)?.slice(0, 100) ?? "";
  const page = await attempt(() => listVehicles({ status, query: query || undefined, limit: 25 }));
  return <VehicleList tab={status ?? "all"} query={query} initial={page.data} error={page.error?.friendly ?? null} />;
}

function ListSkeleton() {
  return (
    <div className="flex flex-col gap-4" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-8 w-1/2" />
      <Card className="flex flex-col gap-2 p-4">
        {Array.from({ length: 8 }, (_, i) => (
          <Skeleton key={i} className="h-11" />
        ))}
      </Card>
    </div>
  );
}
