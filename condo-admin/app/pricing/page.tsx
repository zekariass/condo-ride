import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Pricing" };

export default function PricingPage() {
  return <PlannedScreen href="/pricing" />;
}
