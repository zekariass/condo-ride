import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Schedules & trips" };

export default function SchedulesAndTripsPage() {
  return <PlannedScreen href="/trips" />;
}
