import type { ReactNode } from "react";

import { Sidebar } from "@/components/sidebar";

/** A01 shell: fixed sidebar + main column. proxy.ts sends signed-out requests to /login first. */
export default function ConsoleLayout({ children }: { children: ReactNode }) {
  return (
    <div className="flex min-h-screen">
      <Sidebar />
      <main className="min-w-0 flex-1 px-8 py-6">{children}</main>
    </div>
  );
}
