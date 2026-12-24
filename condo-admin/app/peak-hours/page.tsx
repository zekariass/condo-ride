import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Peak hours & alerts" };

export default function PeakHoursAndAlertsPage() {
  return <PlannedScreen href="/peak-hours" />;
}
