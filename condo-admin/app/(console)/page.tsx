import type { Metadata } from "next";
import { Suspense } from "react";

import { Home } from "@/components/dashboard/home";
import { HoursCard } from "@/components/dashboard/hours-card";
import { Kpis } from "@/components/dashboard/kpis";
import { LiveCard } from "@/components/dashboard/live-card";
import { Refresh } from "@/components/dashboard/refresh";
import { RoutePerformance } from "@/components/dashboard/route-performance";
import { Skeleton } from "@/components/ui";
import { getMe, getNow, getPeakDemand, listLiveRides } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { formatAddisTime } from "@/lib/format";
import { addisDayAhead } from "@/lib/peak-hours";
import { peakNow } from "@/lib/reports";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

const d = t.dashboard;

export const metadata: Metadata = { title: "Dashboard" };

/** A01 · How today goes (Figma 26:5). Somebody without these figures sees the sections they work in. */
export default function DashboardPage({ searchParams }: PageProps<"/">) {
  return (
    <section className="flex flex-col gap-5">
      <Suspense fallback={<Skeleton className="h-13 w-80 bg-white" />}>
        <Today searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function Today({ searchParams }: Pick<PageProps<"/">, "searchParams">) {
  const [me, params] = await Promise.all([getMe(), searchParams]);
  if (!can(me.roles, "reports.read")) return <Home name={me.fullName} roles={me.roles} />;
  const live = can(me.roles, "rides.read");
  return (
    <>
      <Refresh />
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{d.title}</h1>
        <p className="min-h-5 text-[13px] text-muted">
          <Suspense fallback={null}>
            <Subtitle />
          </Suspense>
        </p>
      </header>
      <Suspense fallback={<Skeleton className="h-31 rounded-card bg-white" />}>
        <Kpis />
      </Suspense>
      <div className={`grid grid-cols-1 items-start gap-4 ${live ? "xl:grid-cols-[5fr_3fr]" : ""}`}>
        {live ? (
          <Suspense fallback={<Skeleton className="h-105 rounded-card bg-white" />}>
            <Live />
          </Suspense>
        ) : null}
        <Suspense fallback={<Skeleton className="h-105 rounded-card bg-white" />}>
          <HoursCard tomorrow={params.day === "tomorrow"} />
        </Suspense>
      </div>
      <Suspense fallback={<Skeleton className="h-80 rounded-card bg-white" />}>
        <RoutePerformance />
      </Suspense>
    </>
  );
}

const longDay = new Intl.DateTimeFormat("en-GB", { timeZone: "Africa/Addis_Ababa", weekday: "long", day: "numeric", month: "short", year: "numeric" });

async function Subtitle() {
  const now = await getNow();
  const demand = await attempt(() => getPeakDemand(addisDayAhead(now, 0)));
  const peak = peakNow(demand.data?.items ?? [], now);
  const hours = peak ? ("until" in peak ? d.peakUntil(formatAddisTime(peak.until)) : d.peakFrom(formatAddisTime(peak.from))) : null;
  return <>{[longDay.format(now), hours].filter(Boolean).join(" · ")}</>;
}

async function Live() {
  const rides = await attempt(listLiveRides);
  return <LiveCard initial={rides.data} error={rides.error?.friendly ?? null} />;
}
