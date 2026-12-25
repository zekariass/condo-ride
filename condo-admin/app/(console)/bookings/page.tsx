import type { Metadata } from "next";

import { PlannedScreen } from "@/components/planned-screen";

export const metadata: Metadata = { title: "Bookings" };

export default function BookingsPage() {
  return <PlannedScreen href="/bookings" />;
}
