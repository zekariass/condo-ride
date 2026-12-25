import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Passengers" };

export default function PassengersPage() {
  return <PlannedScreen href="/passengers" />;
}
