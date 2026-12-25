import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { StaffDetail } from "@/components/staff/staff-detail";
import { Card, cls, ErrorState, Skeleton } from "@/components/ui";
import { getMe, getStaffMember, listCommunities } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Staff member" };

/** A06a · Staff detail (Figma 64:64; own account / last admin 65:160). */
export default function StaffMemberPage({ params }: PageProps<"/settings/staff/[id]">) {
  return (
    <Suspense fallback={<Skeleton className="h-150 rounded-card" />}>
      <Detail params={params} />
    </Suspense>
  );
}

async function Detail({ params }: Pick<PageProps<"/settings/staff/[id]">, "params">) {
  const [{ id }, me] = await Promise.all([params, getMe()]);
  if (!can(me.roles, "staff.manage")) return <NoAccess title={t.staffAdmin.needsAdmin} body={t.staffAdmin.needsAdminBody} />;
  const [member, communities] = await Promise.all([attempt(() => getStaffMember(id)), attempt(listCommunities)]);
  if (member.error)
    return (
      <Card>
        <ErrorState
          message={member.error.friendly}
          action={
            <Link href="/settings/staff" className={cls.btnSecondary}>
              {t.staffAdmin.title}
            </Link>
          }
        />
      </Card>
    );
  return (
    <StaffDetail
      key={member.data.id}
      member={member.data}
      isSelf={member.data.id === me.id}
      communities={(communities.data ?? []).map((c) => ({ id: c.id, name: c.nameEn }))}
    />
  );
}
