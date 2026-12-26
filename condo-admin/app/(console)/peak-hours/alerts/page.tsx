import type { Metadata } from "next";

import { DemandPage } from "@/components/demand/shell";
import { Unmet } from "@/components/demand/unmet";
import { ErrorState } from "@/components/ui";
import { getUnmetDemand } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Unmet alerts" };

/** A09a · Unmet alerts (Figma 94:543). */
export default function UnmetAlertsPage() {
  return (
    <DemandPage tab="alerts">
      {async () => {
        const unmet = await attempt(getUnmetDemand);
        return unmet.data ? <Unmet unmet={unmet.data} /> : <ErrorState message={unmet.error?.friendly ?? t.demand.failed} />;
      }}
    </DemandPage>
  );
}
