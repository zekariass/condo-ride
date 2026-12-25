import Link from "next/link";

import { Card, EmptyState, RouteCode } from "@/components/ui";
import type { RouteSummary } from "@/lib/api-types";
import { CATEGORY_CODES, type FareTable } from "@/lib/api-types-m3a";
import { inEffectAt, isOpen, newestFirst, phaseOf } from "@/lib/pricing";
import { categoryLabel, t } from "@/lib/strings";

import { PhaseBadge } from "./parts";

const r = t.pricing.routes;

/** Every route by vehicle category: which fixed fares are live and which changes are open. Links to A03b. */
export function FaresOverview({ routes, tables, now }: { routes: RouteSummary[]; tables: FareTable[]; now: number }) {
  const shown = routes.filter((x) => x.status !== "RETIRED").toSorted((a, b) => a.code.localeCompare(b.code, "en", { numeric: true }));
  if (!shown.length)
    return (
      <Card>
        <EmptyState message={r.empty} />
      </Card>
    );
  return (
    <Card className="flex flex-col gap-3 p-5">
      <p className="text-[13px] text-muted">{r.intro}</p>
      <div className="overflow-x-auto rounded-control border border-line">
        <table className="w-full text-left text-[13px]">
          <thead className="bg-canvas text-xs text-muted">
            <tr>
              {[r.route, ...CATEGORY_CODES.map(categoryLabel)].map((h) => (
                <th key={h} scope="col" className="px-3.5 py-2.5 font-medium">
                  {h}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {shown.map((route) => (
              <tr key={route.id} className="border-t border-line">
                <th scope="row" className="px-3.5 py-2.5 font-semibold">
                  <span className="flex items-center gap-2.5">
                    <RouteCode code={route.code} status={route.status} />
                    {route.nameEn}
                  </span>
                </th>
                {CATEGORY_CODES.map((code) => {
                  if (!route.currentVersion)
                    return (
                      <td key={code} className="px-3.5 py-2.5 text-xs text-muted">
                        {r.noStops}
                      </td>
                    );
                  const own = newestFirst(tables.filter((x) => x.routeId === route.id && x.categoryCode === code));
                  const live = inEffectAt(own, now);
                  const scheduled = own.find((x) => phaseOf(x, now) === "SCHEDULED");
                  const open = own.find(isOpen);
                  const label = live ? r.live(live.version) : scheduled ? r.scheduled(scheduled.version) : r.none;
                  return (
                    <td key={code} className="px-3.5 py-2">
                      <Link
                        href={`/routes/${encodeURIComponent(route.id)}/pricing?category=${code}`}
                        aria-label={`${route.code}, ${categoryLabel(code)}: ${label}`}
                        className="flex flex-wrap items-center gap-2 rounded-lg py-1 font-medium text-teal hover:text-teal-dark hover:underline focus-visible:outline-2 focus-visible:outline-teal"
                      >
                        {label}
                        {live && scheduled ? <PhaseBadge rule={scheduled} now={now} /> : null}
                        {open ? <PhaseBadge rule={open} now={now} /> : null}
                      </Link>
                    </td>
                  );
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </Card>
  );
}
