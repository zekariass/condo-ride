"use client";

import { AlertTriangle, Maximize2 } from "lucide-react";
import Link from "next/link";

import { LegendKey } from "@/components/reports/bars";
import { LiveMap } from "@/components/rides/live-map";
import { useLiveRides } from "@/components/rides/use-live-rides";
import { Card, cls, ErrorState } from "@/components/ui";
import { Pill } from "@/components/verification/badges";
import type { LiveRide, LiveRides } from "@/lib/api-types-m3c";
import { t } from "@/lib/strings";

const l = t.dashboard.live;

/** A few minutes are the traffic; from here on somebody should look. */
const LATE_MINUTES = 5;

const isLate = (r: LiveRide) => !!r.attention || r.delayMinutes >= LATE_MINUTES;
const WORST = ["OVERDUE", "LATE_START", undefined, "STALE_POSITION"];
const rank = (r: LiveRide) => WORST.indexOf(r.attention ?? undefined);

function what(r: LiveRide): string {
  const { code } = r.ride.route;
  const { plate } = r.ride.vehicle;
  if (r.attention === "OVERDUE") return l.overdue(code, plate);
  if (r.attention === "LATE_START") return l.lateStart(code, plate);
  if (r.attention === "STALE_POSITION") return l.stale(code, plate);
  return l.behind(code, plate, r.delayMinutes) + (r.nextStop ? l.next(r.nextStop.nameEn) : "");
}

/** The live map in small, with the trip that most needs a look. Selecting a vehicle does nothing here. */
export function LiveCard({ initial, error }: { initial: LiveRides | null; error: string | null }) {
  const { rides } = useLiveRides(initial);
  const items = rides?.items ?? [];
  const running = items.filter((r) => r.ride.status === "IN_PROGRESS").length;
  const late = items.filter(isLate).sort((a, b) => rank(a) - rank(b) || b.delayMinutes - a.delayMinutes);
  const m = t.liveMap.map;
  return (
    <Card className="flex min-w-0 flex-col gap-3 p-4">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
        <h2 className="text-base font-bold">{l.title}</h2>
        <Pill tone="info">{l.inProgress(running)}</Pill>
        <Link href="/live-map" className={`${cls.iconBtn} ml-auto`} aria-label={l.open} title={l.open}>
          <Maximize2 size={15} aria-hidden />
        </Link>
      </div>
      <div className="flex flex-wrap gap-x-3 gap-y-1">
        <LegendKey className="bg-teal" label={m.onTheWay} />
        <LegendKey className="bg-amber" label={m.lateStart} />
        <LegendKey className="bg-danger" label={m.overdue} />
        <LegendKey className="bg-muted" label={m.oldPosition} />
      </div>
      {rides ? (
        <>
          <LiveMap rides={items} selectedId={null} onSelect={() => {}} className="h-80" />
          {late.length ? (
            <div className="flex items-center gap-2.5 rounded-control bg-danger-light px-3 py-2.5 text-[13px] font-medium text-danger" role="status">
              <AlertTriangle size={16} className="shrink-0" aria-hidden />
              <span className="min-w-0 flex-1">
                {what(late[0])}
                {late.length > 1 ? l.more(late.length - 1) : ""}
              </span>
              <Link href="/live-map" className="shrink-0 font-semibold underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-danger">
                {l.view}
              </Link>
            </div>
          ) : (
            <p className="text-[13px] text-muted">{items.length ? l.allWell : l.nothing}</p>
          )}
        </>
      ) : (
        <ErrorState message={error ?? t.common.loading} />
      )}
    </Card>
  );
}
