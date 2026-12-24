import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Drivers" };

export default function DriversPage() {
  return <PlannedScreen href="/drivers" />;
}
