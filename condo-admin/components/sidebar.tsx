import { Suspense } from "react";

import { NAV } from "./nav";
import { NavLink, NavLinkFallback } from "./nav-link";
import { AlarmBadge } from "./safety/alarm";
import { StaffCard, StaffCardSkeleton } from "./staff-card";
import { SupportForStaff } from "./support/support-for-staff";

/** A01 sidebar (Figma node 26:6): brand, grouped navigation, signed-in staff member with sign-out. */
export function Sidebar() {
  return (
    <aside className="sticky top-0 flex h-screen w-62 shrink-0 flex-col gap-1 overflow-y-auto bg-sidebar px-4 py-5">
      <div className="flex items-center gap-3 px-2 pb-4">
        <span className="flex size-8 items-center justify-center rounded-lg bg-amber text-base font-bold text-ink" aria-hidden>
          C
        </span>
        <span className="flex flex-col leading-tight">
          <span className="text-base font-semibold text-white">Condo Ride</span>
          <span className="text-[11px] text-sidebar-muted">Admin console</span>
        </span>
      </div>
      <nav aria-label="Main" className="flex flex-col gap-1">
        {NAV.map((section) => (
          <div key={section.title} className="flex flex-col gap-0.5">
            <h2 className="px-2 pt-3 pb-2 text-[10px] font-semibold tracking-widest text-sidebar-heading uppercase">
              {section.title}
            </h2>
            {section.items.map(({ href, label, icon: Icon }) => {
              const content = (
                <>
                  <Icon size={18} aria-hidden />
                  {label}
                  {href === "/safety" ? <AlarmBadge /> : null}
                  {href === "/support" ? (
                    <Suspense fallback={null}>
                      <SupportForStaff />
                    </Suspense>
                  ) : null}
                </>
              );
              // The active state reads the pathname; the fallback keeps the sidebar in the prerendered shell.
              return (
                <Suspense key={href} fallback={<NavLinkFallback href={href}>{content}</NavLinkFallback>}>
                  <NavLink href={href}>{content}</NavLink>
                </Suspense>
              );
            })}
          </div>
        ))}
      </nav>
      <div className="mt-auto pt-4">
        {/* Reads the session cookie, so it streams in behind its own boundary. */}
        <Suspense fallback={<StaffCardSkeleton />}>
          <StaffCard />
        </Suspense>
      </div>
    </aside>
  );
}
