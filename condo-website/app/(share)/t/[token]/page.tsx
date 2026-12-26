import type { Metadata } from "next";
import { Suspense } from "react";

import { SharedTripPage, Waiting } from "@/components/shared-trip";

/** Nothing about the trip: chat apps show title and description of a link to everybody in the chat. */
export const metadata: Metadata = {
  title: "Shared trip",
  description: "Follow a Condo Ride trip.",
  robots: { index: false, follow: false },
  referrer: "no-referrer",
};

/** W02 A trip somebody shared (Figma 100:658). The browser asks the API itself, so the link stays out of this server. */
export default function Page() {
  return (
    <main className="flex flex-1 flex-col bg-canvas">
      <Suspense fallback={<Waiting />}>
        <SharedTripPage />
      </Suspense>
    </main>
  );
}
