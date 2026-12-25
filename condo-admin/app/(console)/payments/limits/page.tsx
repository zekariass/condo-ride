import type { Metadata } from "next";

import { Limits } from "@/components/payments/limits";
import { PaymentsPage } from "@/components/payments/shell";
import { Card, ErrorState } from "@/components/ui";
import { getCashLimits, getNow } from "@/lib/admin-api";
import { attempt } from "@/lib/api";

export const metadata: Metadata = { title: "Cash limits" };

/** A08c · When new cash bookings stop (Figma 83:1046). */
export default function CashLimitsPage() {
  return (
    <PaymentsPage tab="limits">
      {async (access) => {
        const limits = await attempt(getCashLimits);
        if (limits.error)
          return (
            <Card>
              <ErrorState message={limits.error.friendly} />
            </Card>
          );
        return <Limits limits={limits.data} now={await getNow()} access={access} />;
      }}
    </PaymentsPage>
  );
}
