import type { Metadata } from "next";

import { Checks } from "@/components/payments/checks";
import { PaymentsPage } from "@/components/payments/shell";
import { Card, ErrorState } from "@/components/ui";
import { getChecks } from "@/lib/admin-api";
import { attempt } from "@/lib/api";

export const metadata: Metadata = { title: "Account checks" };

/** A08d · Account checks (Figma 83:1276). */
export default function AccountChecksPage() {
  return (
    <PaymentsPage tab="checks">
      {async (access) => {
        const checks = await attempt(getChecks);
        if (checks.error)
          return (
            <Card>
              <ErrorState message={checks.error.friendly} />
            </Card>
          );
        return <Checks checks={checks.data} access={access} />;
      }}
    </PaymentsPage>
  );
}
