"use client";

import { Route as RouteIcon } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useState } from "react";

import { EmptyState, RouteCode, StatusBadge } from "@/components/ui";
import type { RouteStatus, RouteSummary } from "@/lib/api-types";
import { formatKm } from "@/lib/format";
import { DIRECTION_LABEL, STATUS_LABEL, t } from "@/lib/strings";

const ORDER: Record<RouteStatus, number> = { ACTIVE: 0, PAUSED: 1, DRAFT: 2, RETIRED: 3 };

/** Left column of A03: every route with code, name, direction, stop count, distance and status. */
export function RouteList({ routes }: { routes: RouteSummary[] }) {
  const pathname = usePathname();
  const [status, setStatus] = useState<RouteStatus | "">("");
  const shown = routes
    .filter((r) => !status || r.status === status)
    .sort((a, b) => ORDER[a.status] - ORDER[b.status] || a.code.localeCompare(b.code, "en", { numeric: true }));

  if (routes.length === 0) {
    return (
      <EmptyState
        icon={<RouteIcon size={20} aria-hidden />}
        message={t.routes.emptyList}
        action={
          <Link href="/routes/new" className="text-[13px] font-semibold text-teal hover:text-teal-dark">
            {t.routes.newRoute}
          </Link>
        }
      />
    );
  }

  return (
    <nav aria-label={t.routes.listLabel} className="flex flex-col gap-1.5">
      <label className="sr-only" htmlFor="route-status-filter">
        {t.routes.filterAll}
      </label>
      <select
        id="route-status-filter"
        value={status}
        onChange={(e) => setStatus(e.target.value as RouteStatus | "")}
        className="mb-1 h-8 rounded-lg border border-line bg-white px-2 text-xs font-medium text-ink focus:border-teal focus:outline-none"
      >
        <option value="">{t.routes.filterAll}</option>
        {(Object.keys(STATUS_LABEL) as RouteStatus[]).map((s) => (
          <option key={s} value={s}>
            {STATUS_LABEL[s]} ({routes.filter((r) => r.status === s).length})
          </option>
        ))}
      </select>
      {shown.length === 0 ? <p className="px-2 py-6 text-center text-xs text-muted">{t.routes.emptyFiltered}</p> : null}
      <ul className="flex flex-col gap-1.5">
        {shown.map((r) => {
          const href = `/routes/${encodeURIComponent(r.id)}`;
          const active = pathname === href || pathname === `${href}/pricing`;
          return (
            <li key={r.id}>
              <Link
                href={href}
                aria-current={active ? "page" : undefined}
                className={`flex items-center gap-2.5 rounded-control p-2.5 transition-colors ${active ? "bg-teal-bg" : "hover:bg-canvas"}`}
              >
                <RouteCode code={r.code} status={r.status} />
                <span className="flex min-w-0 flex-1 flex-col">
                  <span className="truncate text-[13px] font-semibold text-ink">{r.nameEn}</span>
                  <span className="truncate text-[11px] text-muted">
                    {DIRECTION_LABEL[r.directionType]} · {t.routes.stopsKm(r.stopCount, formatKm(r.currentVersion?.distanceM))}
                  </span>
                </span>
                {r.status !== "ACTIVE" ? <StatusBadge status={r.status} /> : null}
              </Link>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}
