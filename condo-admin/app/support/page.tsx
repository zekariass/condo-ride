import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Support" };

export default function SupportPage() {
  return <PlannedScreen href="/support" />;
}
