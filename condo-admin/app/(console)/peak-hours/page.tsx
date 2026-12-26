import type { Metadata } from "next";

import { Board } from "@/components/demand/board";
import { DemandPage } from "@/components/demand/shell";
import { ErrorState } from "@/components/ui";
import { getNow, getPeakDemand } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { formatDay } from "@/lib/format";
import { addisDayAhead } from "@/lib/peak-hours";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Peak hours & alerts" };

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

/** A09 · Demand and seats (Figma 94:177). */
export default function PeakDemandPage({ searchParams }: PageProps<"/peak-hours">) {
  return (
    <DemandPage tab="demand">
      {async () => {
        const asked = one((await searchParams).date);
        const now = await getNow();
        const day = (ahead: number) => addisDayAhead(now, ahead);
        const date = asked && /^\d{4}-\d{2}-\d{2}$/.test(asked) ? asked : day(0);
        const report = await attempt(() => getPeakDemand(date));
        if (!report.data) return <ErrorState message={report.error?.friendly ?? t.demand.failed} />;
        const days = [
          { value: day(0), label: t.demand.board.today },
          { value: day(1), label: t.demand.board.tomorrow },
          { value: day(2), label: formatDay(day(2)) },
        ];
        // A link to another day: it is shown with the others.
        if (!days.some((x) => x.value === date)) days.unshift({ value: date, label: formatDay(date) });
        return <Board report={report.data} days={days} />;
      }}
    </DemandPage>
  );
}
