import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { StaffDirectory } from "@/components/staff/staff-directory";
import { Card, ErrorState, Skeleton } from "@/components/ui";
import { getMe, listCommunities, listStaff } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Staff" };

/** A06 · Staff (Figma 63:64). PLATFORM_ADMIN only. */
export default function StaffPage() {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <p className="text-xs font-semibold text-teal">
          <Link href="/settings" className="hover:text-teal-dark">
            {t.staffAdmin.breadcrumb}
          </Link>
        </p>
        <h1 className="text-2xl font-bold tracking-tight">{t.staffAdmin.title}</h1>
        <p className="text-[13px] text-muted">{t.staffAdmin.subtitle}</p>
      </header>
      <Suspense fallback={<ListSkeleton />}>
        <Directory />
      </Suspense>
    </section>
  );
}

async function Directory() {
  const me = await getMe();
  if (!can(me.roles, "staff.manage")) return <NoAccess title={t.staffAdmin.needsAdmin} body={t.staffAdmin.needsAdminBody} />;
  const [staff, communities] = await Promise.all([attempt(listStaff), attempt(listCommunities)]);
  if (staff.error)
    return (
      <Card>
        <ErrorState message={staff.error.friendly} />
      </Card>
    );
  return <StaffDirectory staff={staff.data} meId={me.id} communities={(communities.data ?? []).map((c) => ({ id: c.id, name: c.nameEn }))} />;
}

function ListSkeleton() {
  return (
    <Card className="flex flex-col gap-2 p-4" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      {Array.from({ length: 6 }, (_, i) => (
        <Skeleton key={i} className="h-11" />
      ))}
    </Card>
  );
}
