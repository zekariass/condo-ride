"use client";

import { ChevronRight } from "lucide-react";
import Link from "next/link";

import { Card, EmptyState, ErrorState } from "@/components/ui";
import { listDriversAction } from "@/lib/actions/verification";
import { DRIVER_QUEUE_TABS, type DriverCounts, type DriverListItem, type DriverPage } from "@/lib/api-types-m2";
import { formatAddisDate } from "@/lib/format";
import { DRIVER_STATUS_LABEL, operatorLabel, t } from "@/lib/strings";

import { DriverStatusBadge, PlateChip } from "./badges";
import { LoadMore, SearchBox, StatusTabs, usePaged } from "./list-parts";

/** A02 queue: status tabs with counts, search, oldest submitted first, "Load more" by cursor. */
export function DriverQueue({
  tab,
  query,
  counts,
  initial,
  error,
}: {
  tab: string;
  query: string;
  counts: DriverCounts | null;
  initial: DriverPage | null;
  error: string | null;
}) {
  const d = t.drivers;
  const status = tab === "all" ? undefined : tab;
  const { items, hasMore, loadMore, loading, error: moreError } = usePaged<DriverListItem>(initial, (cursor) => listDriversAction(status, query, cursor));
  const total = counts ? Object.values(counts).reduce((a, b) => a + b, 0) : undefined;
  const href = (value: string) => {
    const qs = new URLSearchParams({ status: value });
    if (query) qs.set("query", query);
    return `/drivers?${qs}`;
  };

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <StatusTabs
          label={d.title}
          current={tab}
          href={href}
          tabs={[
            ...DRIVER_QUEUE_TABS.map((s) => ({ value: s, label: DRIVER_STATUS_LABEL[s], count: counts?.[s] })),
            { value: "all", label: d.all, count: total },
          ]}
        />
        <SearchBox id="driver-query" label={d.search} value={query} params={{ status: tab }} />
      </div>
      <Card className="overflow-hidden">
        {error ? (
          <ErrorState message={error} />
        ) : items.length === 0 ? (
          <EmptyState message={query ? d.emptySearch : d.empty} />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-[13px]">
              <thead className="border-b border-line bg-canvas/60 text-[11px] font-semibold tracking-wide text-muted uppercase">
                <tr>
                  <th className="px-4 py-2.5">{d.col.driver}</th>
                  <th className="px-4 py-2.5">{d.col.operator}</th>
                  <th className="px-4 py-2.5">{d.col.vehicle}</th>
                  <th className="px-4 py-2.5">{d.col.documents}</th>
                  <th className="px-4 py-2.5">{d.col.submitted}</th>
                  <th className="px-4 py-2.5">{d.col.status}</th>
                  <th className="w-8 px-2" aria-hidden />
                </tr>
              </thead>
              <tbody>
                {items.map((x) => (
                  <tr key={x.id} className="border-b border-line last:border-0 hover:bg-canvas/50">
                    <td className="px-4 py-3">
                      <Link href={`/drivers/${x.id}`} className="flex flex-col font-semibold text-ink hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
                        {x.name}
                        <span className="text-xs font-normal text-muted">{x.phoneMasked}</span>
                      </Link>
                    </td>
                    <td className="px-4 py-3 text-muted">{operatorLabel(x.operatorType)}</td>
                    <td className="px-4 py-3">{x.vehicle ? <PlateChip plate={x.vehicle.plate} /> : <span className="text-muted">{d.noVehicle}</span>}</td>
                    <td className="px-4 py-3">
                      <DocsMeter approved={x.documentsApproved} required={x.documentsRequired} />
                    </td>
                    <td className="px-4 py-3 whitespace-nowrap text-muted">{x.submittedAt ? formatAddisDate(x.submittedAt) : d.notSubmitted}</td>
                    <td className="px-4 py-3">
                      <DriverStatusBadge status={x.status} />
                    </td>
                    <td className="px-2 text-muted">
                      <ChevronRight size={16} aria-hidden />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {!error && items.length ? <LoadMore shown={d.showing(items.length)} label={d.loadMore} hasMore={hasMore} loading={loading} error={moreError} onMore={loadMore} /> : null}
      </Card>
    </div>
  );
}

export function DocsMeter({ approved, required }: { approved: number; required: number }) {
  const pct = required ? Math.round((approved / required) * 100) : 0;
  return (
    <span className="flex items-center gap-2 whitespace-nowrap">
      <span className="h-1.5 w-16 overflow-hidden rounded-full bg-canvas" aria-hidden>
        <span className={`block h-full rounded-full ${approved === required ? "bg-success" : "bg-teal"}`} style={{ width: `${pct}%` }} />
      </span>
      <span className="text-xs text-muted">{t.drivers.docsOf(approved, required)}</span>
    </span>
  );
}
