import { KeyRound, LogOut } from "lucide-react";
import Link from "next/link";

import { getMe } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { signOut } from "@/lib/actions/auth";
import { initials } from "@/lib/format";
import { ROLE_LABEL } from "@/lib/roles";
import { t } from "@/lib/strings";

/** Signed-in staff member (GET /admin/v1/me), change password and sign-out, at the foot of the sidebar. */
export async function StaffCard() {
  const res = await attempt(getMe);
  const staff = res.data;
  return (
    <div className="flex items-center gap-2.5 rounded-control bg-white/5 px-2.5 py-2">
      <span className="flex size-8 shrink-0 items-center justify-center rounded-full bg-teal text-xs font-semibold text-white" aria-hidden>
        {staff ? initials(staff.fullName) : "?"}
      </span>
      <span className="flex min-w-0 flex-1 flex-col leading-tight">
        <span className="truncate text-[13px] font-semibold text-white">{staff?.fullName ?? t.staff.unavailable}</span>
        <span className="truncate text-[11px] text-sidebar-muted">
          {staff ? (staff.roles[0] ? ROLE_LABEL[staff.roles[0].role] : staff.email) : res.error?.friendly}
        </span>
      </span>
      <Link
        href="/password"
        title={t.staff.changePassword}
        className="flex size-8 items-center justify-center rounded-md text-sidebar-text transition-colors hover:bg-white/10 hover:text-white focus-visible:outline-2 focus-visible:outline-amber"
      >
        <KeyRound size={16} aria-hidden />
        <span className="sr-only">{t.staff.changePassword}</span>
      </Link>
      <form action={signOut}>
        <button
          type="submit"
          title={t.staff.signOut}
          className="flex size-8 items-center justify-center rounded-md text-sidebar-text transition-colors hover:bg-white/10 hover:text-white focus-visible:outline-2 focus-visible:outline-amber"
        >
          <LogOut size={16} aria-hidden />
          <span className="sr-only">{t.staff.signOut}</span>
        </button>
      </form>
    </div>
  );
}

export function StaffCardSkeleton() {
  return (
    <div className="flex items-center gap-2.5 rounded-control bg-white/5 px-2.5 py-2" aria-hidden>
      <span className="size-8 animate-pulse rounded-full bg-white/10" />
      <span className="flex flex-1 flex-col gap-1.5">
        <span className="h-3 w-24 animate-pulse rounded bg-white/10" />
        <span className="h-2.5 w-16 animate-pulse rounded bg-white/10" />
      </span>
    </div>
  );
}
