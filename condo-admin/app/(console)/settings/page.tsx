import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Settings" };

export default function SettingsPage() {
  return <PlannedScreen href="/settings" />;
}
