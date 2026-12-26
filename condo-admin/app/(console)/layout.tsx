import { Suspense, type ReactNode } from "react";

import { PasswordGuard } from "@/components/password-guard";
import { AlarmForStaff } from "@/components/safety/alarm-for-staff";
import { Sidebar } from "@/components/sidebar";

/** A01 shell: fixed sidebar + main column. proxy.ts sends signed-out requests to /login first. */
export default function ConsoleLayout({ children }: { children: ReactNode }) {
  return (
    <div className="flex min-h-screen">
      <Suspense fallback={null}>
        <PasswordGuard />
      </Suspense>
      <Sidebar />
      <main className="min-w-0 flex-1 px-8 py-6">
        {/* Reads the session, so it streams in behind its own boundary. */}
        <Suspense fallback={null}>
          <AlarmForStaff />
        </Suspense>
        {children}
      </main>
    </div>
  );
}
