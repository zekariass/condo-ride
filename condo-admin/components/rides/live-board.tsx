"use client";

import { AlertTriangle, Map as MapIcon } from "lucide-react";
import { useState } from "react";

import { Banner, Card, EmptyState, ErrorState, RouteCode } from "@/components/ui";
import { PlateChip } from "@/components/verification/badges";
import type { LiveRide, LiveRides, RideAttention } from "@/lib/api-types-m3c";
import { formatAddisTime } from "@/lib/format";
import { t } from "@/lib/strings";

import { AttentionBadge, RideStatusBadge } from "./badges";
import { LiveMap } from "./live-map";
import { useLiveRides } from "./use-live-rides";

const URGENCY: Record<RideAttention, number> = { OVERDUE: 0, LATE_START: 1, STALE_POSITION: 2 };
const urgency = (r: LiveRide) => (r.attention ? URGENCY[r.attention] : 3);

/** Live list beside the map, like the places screen: what needs attention first, then by departure as the API sends it. */
export function LiveBoard({ initial, error }: { initial: LiveRides | null; error: string | null }) {
  const { rides, failed } = useLiveRides(initial);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const l = t.liveMap;
  const items = [...(rides?.items ?? [])].sort((a, b) => urgency(a) - urgency(b));
  const onMap = items.filter((r) => r.position).length;

  function selectOnMap(id: string) {
    setSelectedId(id);
    document.getElementById(`live-${id}`)?.scrollIntoView({ block: "nearest" });
  }

  return (
    <div className="flex flex-col gap-4 xl:h-[calc(100vh-9.5rem)] xl:min-h-140 xl:flex-row xl:items-stretch">
      <Card className="flex w-full shrink-0 flex-col gap-2.5 p-3 xl:w-105 xl:overflow-hidden">
        {rides ? (
          <>
            <div className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 px-1">
              <h2 className="text-[15px] font-bold" aria-live="polite">
                {l.count(items.length)}
                {items.length ? <span className="text-xs font-medium text-muted"> · {l.attention(items.filter((r) => r.attention).length)}</span> : null}
              </h2>
              <span className="text-[11px] text-muted" data-updated={rides.serverTime}>
                {l.updated(formatAddisTime(rides.serverTime))}
              </span>
            </div>
            {failed ? (
              <Banner tone="warning">
                <AlertTriangle size={16} className="mt-0.5 shrink-0" aria-hidden />
                {l.refreshFailed(formatAddisTime(rides.serverTime))}
              </Banner>
            ) : null}
            {items.length ? (
              <ul className="-mx-1 flex min-h-0 flex-col gap-0.5 px-1 xl:flex-1 xl:overflow-y-auto" aria-label={l.title}>
                {items.map((r) => (
                  <li key={r.ride.id} id={`live-${r.ride.id}`}>
                    <LiveItem live={r} selected={r.ride.id === selectedId} onSelect={() => setSelectedId(r.ride.id === selectedId ? null : r.ride.id)} />
                  </li>
                ))}
              </ul>
            ) : (
              <EmptyState icon={<MapIcon size={20} aria-hidden />} message={l.empty} />
            )}
          </>
        ) : (
          <ErrorState message={error ?? t.common.loading} />
        )}
      </Card>

      <Card className="flex min-w-0 flex-1 flex-col gap-2.5 p-3">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
          <h2 className="flex-1 text-[15px] font-bold">{l.map.title(onMap)}</h2>
          <Legend className="bg-teal" label={l.map.onTheWay} />
          <Legend className="bg-amber" label={l.map.lateStart} />
          <Legend className="bg-danger" label={l.map.overdue} />
          <Legend className="bg-muted" label={l.map.oldPosition} />
        </div>
        <LiveMap rides={items} selectedId={selectedId} onSelect={selectOnMap} className="h-130 xl:h-auto xl:min-h-0 xl:flex-1" />
        <p className="text-xs text-muted">{l.map.hint}</p>
      </Card>
    </div>
  );
}

function LiveItem({ live, selected, onSelect }: { live: LiveRide; selected: boolean; onSelect: () => void }) {
  const { ride, position, attention, delayMinutes } = live;
  const l = t.liveMap;
  return (
    <button
      type="button"
      aria-pressed={selected}
      onClick={onSelect}
      className={`flex w-full flex-col gap-1.5 rounded-control border p-2.5 text-left focus-visible:outline-2 focus-visible:outline-teal ${selected ? "border-teal bg-teal-bg" : "border-transparent hover:bg-canvas"}`}
    >
      <span className="flex items-center gap-2">
        <RouteCode code={ride.route.code} status="ACTIVE" />
        <span className="min-w-0 flex-1 truncate text-[13px] font-semibold">{ride.route.nameEn}</span>
        <RideStatusBadge status={ride.status} />
      </span>
      <span className="flex flex-wrap items-center gap-x-2 gap-y-1 text-[12px]">
        <span className="text-ink">{whereNow(live)}</span>
        {ride.status === "IN_PROGRESS" ? <span className={delayMinutes ? "font-semibold text-amber-dark" : "text-success"}>{delayMinutes ? l.late(delayMinutes) : l.onTime}</span> : null}
        {attention ? <AttentionBadge attention={attention} /> : null}
      </span>
      <span className="flex flex-wrap items-center gap-x-2 gap-y-1 text-[11px] text-muted">
        <PlateChip plate={ride.vehicle.plate} />
        <span>{ride.driver.firstName}</span>
        <span>{l.seats(ride.seatsBooked, ride.seatsTotal)}</span>
        <span>{position ? l.positionAt(formatAddisTime(position.recordedAt)) : l.noPosition}</span>
      </span>
    </button>
  );
}

function whereNow({ ride, nextStop }: LiveRide): string {
  const l = t.liveMap;
  if (ride.status !== "IN_PROGRESS") {
    const time = formatAddisTime(ride.departureAt);
    return nextStop ? l.leavesFrom(time, nextStop.nameEn) : l.leaves(time);
  }
  if (!nextStop) return l.lastStopPassed;
  if (nextStop.arrivedAt) return l.atStop(nextStop.nameEn);
  return nextStop.eta ? l.nextStop(nextStop.nameEn, formatAddisTime(nextStop.eta), nextStop.approximate) : l.nextStopNoTime(nextStop.nameEn);
}

function Legend({ className, label }: { className: string; label: string }) {
  return (
    <span className="inline-flex items-center gap-1.5 text-[11px] font-medium text-muted">
      <span className={`size-2 rounded-full ${className}`} aria-hidden />
      {label}
    </span>
  );
}
