import type { Metadata } from "next";

import { PaymentReturn } from "@/components/payment-return";

export const metadata: Metadata = { title: "Back to the app" };

/** W06 Where a payment provider sends the browser (Figma 111:393). Ignores whatever the address says about the payment. */
export default function Page() {
  return (
    <main className="flex flex-1 flex-col bg-canvas">
      <PaymentReturn />
    </main>
  );
}
