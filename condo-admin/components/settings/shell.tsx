import Link from "next/link";
import { Suspense, type ReactNode } from "react";

import { NoAccess } from "@/components/role-gate";
import { Card, Skeleton } from "@/components/ui";
import { getMe } from "@/lib/admin-api";
import type { StaffRole } from "@/lib/api-types";
import { can, rolesNeeded, type Ability } from "@/lib/roles";
import { t } from "@/lib/strings";

/** Heading and role gate of the A14 pages. */
export function SettingsPage({ title, subtitle, needs, children }: { title: string; subtitle: string; needs: Ability; children: (roles: readonly StaffRole[]) => Promise<ReactNode> }) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <p className="text-xs font-semibold text-teal">
          <Link href="/settings" className="hover:text-teal-dark">
            {t.settings.title}
          </Link>
        </p>
        <h1 className="text-2xl font-bold tracking-tight">{title}</h1>
        <p className="text-[13px] text-muted">{subtitle}</p>
      </header>
      <Suspense fallback={<SettingsSkeleton />}>
        <Content needs={needs}>{children}</Content>
      </Suspense>
    </section>
  );
}

async function Content({ needs, children }: { needs: Ability; children: (roles: readonly StaffRole[]) => Promise<ReactNode> }) {
  const { roles } = await getMe();
  if (!can(roles, needs)) return <NoAccess title={t.settings.noAccessTitle} body={t.settings.noAccessBody(rolesNeeded(needs))} />;
  return children(roles);
}

function SettingsSkeleton() {
  return (
    <Card className="flex flex-col gap-2 p-4" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      {Array.from({ length: 6 }, (_, i) => (
        <Skeleton key={i} className="h-11" />
      ))}
    </Card>
  );
}
