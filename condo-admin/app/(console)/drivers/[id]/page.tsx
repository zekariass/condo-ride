import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { Card, cls, ErrorState, Skeleton } from "@/components/ui";
import { DriverReview } from "@/components/verification/driver-review";
import { getDriver, getMe } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can, verificationAbilities } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Driver" };

/** A02a · Driver detail and decisions (Figma 57:64 and its states). */
export default function DriverPage({ params }: PageProps<"/drivers/[id]">) {
  return (
    <Suspense fallback={<DetailSkeleton />}>
      <Detail params={params} />
    </Suspense>
  );
}

async function Detail({ params }: Pick<PageProps<"/drivers/[id]">, "params">) {
  const [{ id }, me] = await Promise.all([params, getMe()]);
  if (!can(me.roles, "verification.read")) return <NoAccess title={t.verification.noAccessTitle} body={t.verification.noAccessBody} />;
  const driver = await attempt(() => getDriver(id));
  if (driver.error) {
    return (
      <Card>
        <ErrorState
          message={driver.error.code === "NOT_FOUND" ? t.drivers.notFound : driver.error.friendly}
          action={
            <Link href="/drivers" className={cls.btnSecondary}>
              {t.drivers.back}
            </Link>
          }
        />
      </Card>
    );
  }
  // Keyed by driver so dialogs and the viewer never carry over from one driver to the next.
  return <DriverReview key={driver.data.id} driver={driver.data} can={verificationAbilities(me.roles)} />;
}

function DetailSkeleton() {
  return (
    <div className="flex flex-col gap-5" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-14 w-1/3" />
      <Skeleton className="h-16" />
      <div className="flex flex-col gap-4 xl:flex-row">
        <div className="flex flex-1 flex-col gap-4">
          <Skeleton className="h-64 rounded-card" />
          <Skeleton className="h-72 rounded-card" />
        </div>
        <div className="flex flex-col gap-4 xl:w-90">
          <Skeleton className="h-64 rounded-card" />
          <Skeleton className="h-60 rounded-card" />
        </div>
      </div>
    </div>
  );
}
