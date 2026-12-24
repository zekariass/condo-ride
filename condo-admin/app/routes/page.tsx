import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Routes & stops" };

export default function RoutesAndStopsPage() {
  return <PlannedScreen href="/routes" />;
}
