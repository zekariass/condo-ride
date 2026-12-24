import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Dashboard" };

export default function DashboardPage() {
  return <PlannedScreen href="/" />;
}
