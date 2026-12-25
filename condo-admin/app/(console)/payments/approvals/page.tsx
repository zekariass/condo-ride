import type { Metadata } from "next";

import { Approvals } from "@/components/payments/approvals";
import { PaymentsPage } from "@/components/payments/shell";
import { getNow, listApprovals } from "@/lib/admin-api";
import { attempt } from "@/lib/api";

export const metadata: Metadata = { title: "Payment approvals" };

/** A08b · Requests that need a second person (Figma 83:732). */
export default function PaymentApprovalsPage() {
  return (
    <PaymentsPage tab="approvals">
      {async (access) => {
        const [waiting, decided] = await Promise.all([attempt(() => listApprovals({ status: "PENDING", limit: 25 })), attempt(() => listApprovals({ status: "DECIDED", limit: 25 }))]);
        const list = (x: typeof waiting) => ({ page: x.data, error: x.error?.friendly ?? null });
        return <Approvals waiting={list(waiting)} decided={list(decided)} now={await getNow()} access={access} />;
      }}
    </PaymentsPage>
  );
}
