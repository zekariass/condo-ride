import { ArrowRight } from "lucide-react";
import Link from "next/link";

import { cell, Table } from "@/components/payments/parts";
import { number, percent } from "@/components/reports/route-report";
import { Card, EmptyState, ErrorState, RouteCode } from "@/components/ui";
import { Pill } from "@/components/verification/badges";
import { getNow, getRouteReport } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import type { ReportFigures } from "@/lib/api-types-m7d";
import { formatMinor } from "@/lib/money";
import { addisDay } from "@/lib/payments";
import { routeState } from "@/lib/reports";
import { t } from "@/lib/strings";

const r = t.dashboard.routes;

/** The busiest ones; all of them are in the report. */
const SHOWN = 8;

const TONE = { NO_TRIPS: "muted", HIGH_DEMAND: "warning", LOW_FILL: "muted", HEALTHY: "success" } as const;

const taken = (f: ReportFigures) => f.seatsOffered - f.seatsFree;

export async function RoutePerformance() {
  const today = addisDay(await getNow());
  const report = await attempt(() => getRouteReport({ from: today, to: today }));
  const routes = [...(report.data?.routes ?? [])].sort((a, b) => taken(b.figures) - taken(a.figures) || (b.figures.peopleLooking ?? 0) - (a.figures.peopleLooking ?? 0)).slice(0, SHOWN);
  const numbers = `${cell} whitespace-nowrap tabular-nums`;
  return (
    <Card className="flex flex-col gap-3 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-base font-bold">{r.title}</h2>
        <Link href={`/reports?from=${today}&to=${today}`} className="inline-flex items-center gap-1 text-[13px] font-semibold text-teal hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
          {r.open}
          <ArrowRight size={14} aria-hidden />
        </Link>
      </div>
      {report.error ? (
        <ErrorState message={report.error.friendly} />
      ) : !routes.length ? (
        <EmptyState message={r.empty} />
      ) : (
        <Table head={Object.values(r.col)}>
          {routes.map(({ routeId, code, nameEn, figures: f }) => {
            const state = routeState(f);
            return (
              <tr key={routeId} className="border-t border-line">
                <th scope="row" className={`${cell} font-normal`}>
                  <span className="flex items-center gap-2.5">
                    <RouteCode code={code} status="ACTIVE" />
                    <span className="min-w-36 font-semibold">{nameEn}</span>
                  </span>
                </th>
                <td className={numbers}>{number(f.trips)}</td>
                <td className={numbers}>{number(taken(f))}</td>
                <td className={numbers}>
                  <Fill value={f.seatFillPercent} full={state === "HIGH_DEMAND"} />
                </td>
                <td className={`${numbers} ${f.peopleFoundNone ? "font-semibold text-amber-dark" : ""}`}>{number(f.peopleFoundNone ?? 0)}</td>
                <td className={numbers}>{percent(f.onTimePercent)}</td>
                <td className={numbers}>{formatMinor(Math.round(f.fares.amountMinor / 100) * 100)}</td>
                <td className={cell}>
                  <Pill tone={TONE[state]}>{r.state[state]}</Pill>
                </td>
              </tr>
            );
          })}
        </Table>
      )}
    </Card>
  );
}

function Fill({ value, full }: { value: number | null | undefined; full: boolean }) {
  if (value == null) return <>{percent(value)}</>;
  return (
    <span className="flex items-center gap-2.5">
      <span className="h-1.5 w-20 overflow-hidden rounded-full bg-line" aria-hidden>
        <span className={`block h-full rounded-full ${full ? "bg-amber" : "bg-teal"}`} style={{ width: `${value}%` }} />
      </span>
      <span className="font-semibold">{percent(value)}</span>
    </span>
  );
}
