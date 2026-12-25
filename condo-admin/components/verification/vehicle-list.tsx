"use client";

import { ChevronRight } from "lucide-react";
import Link from "next/link";

import { Card, EmptyState, ErrorState } from "@/components/ui";
import { listVehiclesAction } from "@/lib/actions/verification";
import { VEHICLE_STATUSES, type AdminVehicle, type VehiclePage } from "@/lib/api-types-m2";
import { formatAddisDate, formatPlate } from "@/lib/format";
import { t, VEHICLE_STATUS_LABEL } from "@/lib/strings";

import { PlateChip, VehicleStatusBadge } from "./badges";
import { LoadMore, SearchBox, StatusTabs, usePaged } from "./list-parts";

/** A05 vehicles list (Figma 61:64): status pills, search by plate, make or model, oldest first, "Load more". */
export function VehicleList({ tab, query, initial, error }: { tab: string; query: string; initial: VehiclePage | null; error: string | null }) {
  const v = t.vehicles;
  const status = tab === "all" ? undefined : tab;
  const { items, hasMore, loadMore, loading, error: moreError } = usePaged<AdminVehicle>(initial, (cursor) => listVehiclesAction(status, query, cursor));
  const href = (value: string) => {
    const qs = new URLSearchParams();
    if (value !== "all") qs.set("status", value);
    if (query) qs.set("query", query);
    const s = qs.toString();
    return s ? `/vehicles?${s}` : "/vehicles";
  };

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <StatusTabs label={v.title} current={tab} href={href} tabs={[{ value: "all", label: v.all }, ...VEHICLE_STATUSES.map((s) => ({ value: s, label: VEHICLE_STATUS_LABEL[s] }))]} />
        <SearchBox id="vehicle-query" label={v.search} value={query} params={{ status }} />
      </div>
      <Card className="overflow-hidden">
        {error ? (
          <ErrorState message={error} />
        ) : items.length === 0 ? (
          <EmptyState message={query ? v.emptySearch : v.empty} />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-[13px]">
              <thead className="border-b border-line bg-canvas/60 text-[11px] font-semibold tracking-wide text-muted uppercase">
                <tr>
                  <th className="px-4 py-2.5">{v.col.plate}</th>
                  <th className="px-4 py-2.5">{v.col.vehicle}</th>
                  <th className="px-4 py-2.5">{v.col.category}</th>
                  <th className="px-4 py-2.5">{v.col.seats}</th>
                  <th className="px-4 py-2.5">{v.col.status}</th>
                  <th className="px-4 py-2.5">{v.col.drivers}</th>
                  <th className="px-4 py-2.5">{v.col.added}</th>
                  <th className="w-8 px-2" aria-hidden />
                </tr>
              </thead>
              <tbody>
                {items.map((x) => (
                  <tr key={x.id} className="border-b border-line last:border-0 hover:bg-canvas/50">
                    <td className="px-4 py-3">
                      <Link href={`/vehicles/${x.id}`} className="focus-visible:outline-2 focus-visible:outline-teal" aria-label={`${formatPlate(x)} · ${x.make} ${x.model}`}>
                        <PlateChip plate={formatPlate(x)} />
                      </Link>
                    </td>
                    <td className="px-4 py-3">
                      <span className="flex flex-col">
                        <span className="font-semibold">
                          {x.make} {x.model} {x.modelYear}
                        </span>
                        <span className="text-xs text-muted">
                          {x.colourEn}
                          {x.colourAm ? (
                            <>
                              {" · "}
                              <span lang="am">{x.colourAm}</span>
                            </>
                          ) : null}
                        </span>
                      </span>
                    </td>
                    <td className="px-4 py-3 text-muted">{x.categoryCode}</td>
                    <td className="px-4 py-3">{x.approvedPassengerSeats ?? "—"}</td>
                    <td className="px-4 py-3">
                      <VehicleStatusBadge status={x.status} />
                    </td>
                    <td className="px-4 py-3 text-muted">{x.drivers.filter((r) => r.status === "ACTIVE").length}</td>
                    <td className="px-4 py-3 whitespace-nowrap text-muted">{formatAddisDate(x.createdAt)}</td>
                    <td className="px-2 text-muted">
                      <ChevronRight size={16} aria-hidden />
                    </td>
                  </tr>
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
