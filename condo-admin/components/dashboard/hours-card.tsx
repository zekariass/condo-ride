import { ArrowRight } from "lucide-react";
import Link from "next/link";

import { Bars, LegendKey, Numbers } from "@/components/reports/bars";
import { Card, EmptyState, ErrorState } from "@/components/ui";
import { getNow, getPeakDemand, getSeatsByHour } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import type { PeakDemandReport } from "@/lib/api-types-m5";
import { formatAddisTime } from "@/lib/format";
import { addisDayAhead } from "@/lib/peak-hours";
import { peakRuns } from "@/lib/reports";
import { t } from "@/lib/strings";

import { DayChoice } from "./day-choice";

const h = t.dashboard.hours;
const clock = (hour: number) => `${String(hour).padStart(2, "0")}:00`;

/** Seats by hour of departure, today or tomorrow, and where most of them are missing. */
export async function HoursCard({ tomorrow }: { tomorrow: boolean }) {
  const now = await getNow();
  const [report, demand] = await Promise.all([attempt(() => getSeatsByHour(addisDayAhead(now, tomorrow ? 1 : 0))), attempt(() => getPeakDemand(addisDayAhead(now, 0)))]);
  const hours = report.data?.hours ?? [];
  return (
    <Card className="flex min-w-0 flex-col gap-3 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-base font-bold">{h.title}</h2>
        <DayChoice tomorrow={tomorrow} />
      </div>
      {!report.data ? (
        <ErrorState message={report.error.friendly} />
      ) : hours.some((x) => x.trips) ? (
        <>
          <div className="flex gap-3">
            <LegendKey className="bg-teal" label={h.taken} />
            <LegendKey className="bg-[#c3cad1]" label={h.free} />
          </div>
          <div className="pt-2">
            <Bars
              height={190}
              bands={peakRuns(hours)}
              bandLabel={h.peak}
              bars={hours.map((x, i) => ({
                key: String(x.hour),
                low: x.seatsTaken,
                high: x.seatsFree,
                tick: i % 4 === 0 ? clock(x.hour) : undefined,
                title: h.tip(clock(x.hour), clock(x.hour + 1)),
                lines: [`${h.taken}: ${x.seatsTaken}`, `${h.free}: ${x.seatsFree}`, h.trips(x.trips)],
              }))}
            />
          </div>
          <Numbers label={t.reports.numbers} head={Object.values(h.col)} rows={hours.map((x) => [clock(x.hour), x.trips, x.seatsTaken, x.seatsFree])} />
        </>
      ) : (
        <EmptyState message={h.empty} />
      )}
      {demand.data ? <Missing report={demand.data} now={now} /> : null}
    </Card>
  );
}

function Missing({ report, now }: { report: PeakDemandReport; now: number }) {
  // Most seats short first, as the API sends them.
  const worst = report.items.find((x) => x.seatsShort > 0 && Date.parse(x.end) > now);
  return (
    <div className="flex flex-col gap-1 rounded-control bg-canvas px-3.5 py-3 text-[13px]">
      <span className="font-semibold">{h.missing}</span>
      <span className="text-muted">
        {worst ? h.missingText(`${formatAddisTime(worst.start)}–${formatAddisTime(worst.end)}`, worst.route.code, worst.peopleWaiting, worst.seatsFree) : h.enough}{" "}
        <Link href="/peak-hours" className="inline-flex items-center gap-1 font-semibold text-teal hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
          {h.open}
          <ArrowRight size={13} aria-hidden />
        </Link>
      </span>
    </div>
  );
}
