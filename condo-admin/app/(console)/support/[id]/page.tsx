import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { SupportView } from "@/components/support/support-view";
import { Card, cls, ErrorState, Skeleton } from "@/components/ui";
import { getMe, getSupportCase } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can, supportDesks } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Request" };

/** A11a · One request (Figma 102:571). */
export default function SupportCasePage({ params }: PageProps<"/support/[id]">) {
  return (
    <Suspense fallback={<Skeleton className="h-96 rounded-card" />}>
      <Detail params={params} />
    </Suspense>
  );
}

async function Detail({ params }: Pick<PageProps<"/support/[id]">, "params">) {
  const [{ id }, me] = await Promise.all([params, getMe()]);
  if (!can(me.roles, "support.handle")) return <NoAccess title={t.support.noAccessTitle} body={t.support.noAccessBody} />;
  const view = await attempt(() => getSupportCase(id));
  if (!view.data) {
    return (
      <Card>
        <ErrorState
          message={view.error.code === "NOT_FOUND" ? t.support.notFound : view.error.friendly}
          action={
            <Link href="/support" className={cls.btnSecondary}>
              {t.support.back}
            </Link>
          }
        />
      </Card>
    );
  }
  return <SupportView key={id} view={view.data} desks={supportDesks(me.roles)} />;
}
