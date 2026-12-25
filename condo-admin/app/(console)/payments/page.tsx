import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Payments & payouts" };

export default function PaymentsAndPayoutsPage() {
  return <PlannedScreen href="/payments" />;
}
