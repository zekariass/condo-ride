import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Live map" };

export default function LiveMapPage() {
  return <PlannedScreen href="/live-map" />;
}
