"use client";

import { useRouter } from "next/navigation";
import { useState, useTransition } from "react";

import { Card, cls, EmptyState, ErrorState, RouteCode } from "@/components/ui";
import { PlateChip } from "@/components/verification/badges";
import { LoadMore, StatusTabs, usePaged } from "@/components/verification/list-parts";
import { listRidesAction } from "@/lib/actions/rides";
import { RIDE_STATUSES, type AdminRide, type RidePage } from "@/lib/api-types-m3c";
import { formatAddisDateTime, formatAddisTime } from "@/lib/format";
import { categoryLabel, RIDE_STATUS_LABEL, t } from "@/lib/strings";
import type { TripFilters } from "@/lib/trip-filters";

import { RideStatusBadge } from "./badges";

type Props = { filters: TripFilters; routes: { id: string; label: string }[]; initial: RidePage | null; error: string | null };

function href(f: TripFilters) {
  const qs = new URLSearchParams();
  for (const [k, v] of Object.entries(f)) if (v) qs.set(k, v);
  const s = qs.toString();
  return s ? `/trips?${s}` : "/trips";
}

/** Rides by status, route and departure day. The filters live in the URL, so a reload or a shared link keeps them. */
export function TripList({ filters, routes, initial, error }: Props) {
  const router = useRouter();
  const [navigating, startNav] = useTransition();
  const { items, hasMore, loadMore, loading, error: moreError } = usePaged<AdminRide>(initial, (cursor) => listRidesAction(filters, cursor));
  const v = t.trips;
  const filtered = Object.values(filters).some(Boolean);
  const apply = (next: TripFilters) => startNav(() => router.replace(href(next), { scroll: false }));

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <StatusTabs
          label={v.title}
          current={filters.status ?? "all"}
          href={(value) => href({ ...filters, status: RIDE_STATUSES.find((s) => s === value) })}
          tabs={[{ value: "all", label: v.all }, ...RIDE_STATUSES.map((s) => ({ value: s, label: RIDE_STATUS_LABEL[s] }))]}
        />
        <div className="flex flex-wrap items-end gap-2">
          <label className="flex flex-col gap-1">
            <span className={cls.label}>{v.route}</span>
            <select id="trip-route" value={filters.routeId ?? ""} onChange={(e) => apply({ ...filters, routeId: e.target.value || undefined })} className={`${cls.input} max-w-65 pr-8 text-xs`}>
              <option value="">{v.allRoutes}</option>
              {routes.map((r) => (
                <option key={r.id} value={r.id}>
                  {r.label}
                </option>
              ))}
            </select>
          </label>
          <DayInput id="trip-from" label={v.from} value={filters.from} max={filters.to} onChange={(from) => apply({ ...filters, from })} />
          <DayInput id="trip-to" label={v.to} value={filters.to} min={filters.from} onChange={(to) => apply({ ...filters, to })} />
          {filtered ? (
            <button type="button" onClick={() => apply({})} className="h-10 text-xs font-semibold text-teal hover:text-teal-dark">
              {v.clear}
            </button>
          ) : null}
        </div>
      </div>
      <Card className={`overflow-hidden ${navigating ? "opacity-60" : ""}`}>
        {error ? (
          <ErrorState message={error} action={<button type="button" onClick={() => router.refresh()} className={cls.btnSecondary}>{t.common.retry}</button>} />
        ) : items.length === 0 ? (
          <EmptyState message={filtered ? v.emptyFiltered : v.empty} />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-[13px]">
              <thead className="border-b border-line bg-canvas/60 text-[11px] font-semibold tracking-wide text-muted uppercase">
                <tr>
                  <th className="px-4 py-2.5">{v.col.departure}</th>
                  <th className="px-4 py-2.5">{v.col.route}</th>
                  <th className="px-4 py-2.5">{v.col.driver}</th>
                  <th className="px-4 py-2.5">{v.col.vehicle}</th>
                  <th className="px-4 py-2.5">{v.col.seats}</th>
                  <th className="px-4 py-2.5">{v.col.status}</th>
                </tr>
              </thead>
              <tbody>
                {items.map((ride) => (
                  <TripRow key={ride.id} ride={ride} />
                ))}
              </tbody>
            </table>
          </div>
        )}
        {!error && items.length ? <LoadMore shown={v.showing(items.length)} label={t.drivers.loadMore} hasMore={hasMore} loading={loading} error={moreError} onMore={loadMore} /> : null}
      </Card>
    </div>
  );
}

function TripRow({ ride }: { ride: AdminRide }) {
  const v = t.trips;
  const { vehicle } = ride;
  // When the ride ran, once it did: the planned times are in the first column.
  const ran = ride.completedAt ? v.ended(formatAddisTime(ride.completedAt)) : ride.startedAt ? v.started(formatAddisTime(ride.startedAt)) : null;
  return (
    <tr className="border-b border-line last:border-0">
      <td className="px-4 py-3 whitespace-nowrap">
        <span className="flex flex-col">
          <span className="font-semibold">{formatAddisDateTime(ride.departureAt)}</span>
          <span className="text-xs text-muted">{v.arrives(formatAddisTime(ride.arrivalAt))}</span>
        </span>
      </td>
      <td className="px-4 py-3">
        <span className="flex items-center gap-2">
          <RouteCode code={ride.route.code} status="ACTIVE" />
          <span className="flex min-w-35 flex-col">
            <span>{ride.route.nameEn}</span>
            <span lang="am" className="text-xs text-muted">
              {ride.route.nameAm}
            </span>
          </span>
        </span>
      </td>
      <td className="px-4 py-3">{ride.driver.firstName}</td>
      <td className="px-4 py-3">
        <span className="flex flex-col items-start gap-1">
          <PlateChip plate={vehicle.plate} />
          <span className="text-xs text-muted">
            {categoryLabel(vehicle.categoryCode)} · {vehicle.make} {vehicle.model}
          </span>
        </span>
      </td>
      <td className="px-4 py-3">
        <span className="flex flex-col">
          <span className="whitespace-nowrap">{t.rides.seats(ride.seatsBooked, ride.seatsTotal)}</span>
          {ride.departureCommitment === "CONDITIONAL" && ride.status === "PUBLISHED" ? <span className="text-xs text-muted">{v.conditional}</span> : null}
        </span>
      </td>
      <td className="px-4 py-3">
        <span className="flex flex-col items-start gap-1">
          <RideStatusBadge status={ride.status} />
          {ran ? <span className="text-xs whitespace-nowrap text-muted">{ran}</span> : null}
        </span>
      </td>
    </tr>
  );
}

/**
 * A day typed by hand passes through years like 0002: only a date from {@link FIRST_DAY} on is applied, and what is
 * being typed stays in the field until then.
 */
const FIRST_DAY = "2026-01-01";

function DayInput({ id, label, value = "", min, max, onChange }: { id: string; label: string; value?: string; min?: string; max?: string; onChange: (day: string | undefined) => void }) {
  const [applied, setApplied] = useState(value);
  const [draft, setDraft] = useState(value);
  if (value !== applied) {
    setApplied(value);
    setDraft(value);
  }
  return (
    <label className="flex flex-col gap-1">
      <span className={cls.label}>{label}</span>
      <input
        id={id}
        type="date"
        value={draft}
        min={min ?? FIRST_DAY}
        max={max}
        onChange={(e) => {
          setDraft(e.target.value);
          if (!e.target.value || e.target.value >= FIRST_DAY) onChange(e.target.value || undefined);
        }}
        className={`${cls.input} w-38 text-xs`}
      />
    </label>
  );
}
