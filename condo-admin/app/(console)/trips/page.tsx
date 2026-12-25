import type { Metadata } from "next";
import { Suspense } from "react";

import { TripList } from "@/components/rides/trip-list";
import { NoAccess } from "@/components/role-gate";
import { Card, Skeleton } from "@/components/ui";
import { getMe, listRides, listRoutes } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";
import { readTripFilters, rideQuery } from "@/lib/trip-filters";

export const metadata: Metadata = { title: "Trips" };

/** Every ride by status, route and day (API §2.9.6). */
export default function TripsPage({ searchParams }: PageProps<"/trips">) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{t.trips.title}</h1>
        <p className="text-[13px] text-muted">{t.trips.subtitle}</p>
      </header>
      <Suspense fallback={<ListSkeleton />}>
        <List searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function List({ searchParams }: { searchParams: PageProps<"/trips">["searchParams"] }) {
  const [sp, me] = await Promise.all([searchParams, getMe()]);
  if (!can(me.roles, "rides.read")) return <NoAccess title={t.rides.noAccessTitle} body={t.rides.noAccessBody} />;
  const filters = readTripFilters(sp);
  const [page, routes] = await Promise.all([attempt(() => listRides(rideQuery(filters))), attempt(() => listRoutes())]);
  return (
    <TripList
      filters={filters}
      routes={(routes.data ?? []).map((r) => ({ id: r.id, label: `${r.code} · ${r.nameEn}` }))}
      initial={page.data}
      error={page.error?.friendly ?? null}
    />
  );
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
