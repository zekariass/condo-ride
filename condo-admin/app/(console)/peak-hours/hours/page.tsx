import type { Metadata } from "next";

import { PeakHoursTable } from "@/components/demand/peak-hours";
import { DemandPage } from "@/components/demand/shell";
import { ErrorState } from "@/components/ui";
import { listPeakHours } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Peak hours" };

/** A09b · Peak hours by route (Figma 94:869). */
export default function PeakHoursPage() {
  return (
    <DemandPage tab="hours">
      {async (manage) => {
        const routes = await attempt(listPeakHours);
        return routes.data ? <PeakHoursTable routes={routes.data} manage={manage} /> : <ErrorState message={routes.error?.friendly ?? t.demand.failed} />;
      }}
    </DemandPage>
  );
}
