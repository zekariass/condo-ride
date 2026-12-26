import type { Metadata } from "next";

import { Exports } from "@/components/reports/exports";
import { ReportPage } from "@/components/reports/shell";
import { getNow, listExports } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { FINANCE_EXPORTS, TRANSPORT_EXPORTS } from "@/lib/api-types-m7d";
import { addisDay } from "@/lib/payments";
import { can } from "@/lib/roles";

export const metadata: Metadata = { title: "Exports" };

/** A13a · Files for the authorities (Figma 109:426). */
export default function ExportsPage() {
  return (
    <ReportPage tab="exports">
      {async (roles) => {
        const files = await attempt(() => listExports());
        const kinds = [...(can(roles, "exports.transport") ? TRANSPORT_EXPORTS : []), ...(can(roles, "exports.earnings") ? FINANCE_EXPORTS : [])];
        return <Exports kinds={kinds} today={addisDay(await getNow())} files={files.data} error={files.error?.friendly ?? null} />;
      }}
    </ReportPage>
  );
}
