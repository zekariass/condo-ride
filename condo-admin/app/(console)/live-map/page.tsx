import type { Metadata } from "next";
import { Suspense } from "react";

import { LiveBoard } from "@/components/rides/live-board";
import { NoAccess } from "@/components/role-gate";
import { Card, Skeleton } from "@/components/ui";
import { getMe, listLiveRides } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Live map" };

/** Rides ready to depart or on their way, on a map (API §2.9.6). */
export default function LiveMapPage() {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{t.liveMap.title}</h1>
        <p className="text-[13px] text-muted">{t.liveMap.subtitle}</p>
      </header>
      <Suspense fallback={<BoardSkeleton />}>
        <Board />
      </Suspense>
    </section>
  );
}

async function Board() {
  const me = await getMe();
  if (!can(me.roles, "rides.read")) return <NoAccess title={t.rides.noAccessTitle} body={t.rides.noAccessBody} />;
  const rides = await attempt(listLiveRides);
  return <LiveBoard initial={rides.data} error={rides.error?.friendly ?? null} />;
}

function BoardSkeleton() {
  return (
    <div className="flex flex-col gap-4 xl:flex-row" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Card className="flex w-full flex-col gap-2.5 p-3 xl:w-105">
        {Array.from({ length: 6 }, (_, i) => (
          <Skeleton key={i} className="h-20" />
        ))}
      </Card>
      <Card className="flex-1 p-3">
        <Skeleton className="h-130" />
      </Card>
    </div>
  );
}
