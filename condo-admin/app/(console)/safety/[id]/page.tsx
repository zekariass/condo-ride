import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { IncidentView } from "@/components/safety/incident-view";
import { Card, cls, ErrorState, Skeleton } from "@/components/ui";
import { getIncident, getMe } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Call for help" };

/** A10a · One call for help (Figma 100:343). */
export default function IncidentPage({ params }: PageProps<"/safety/[id]">) {
  return (
    <Suspense fallback={<Skeleton className="h-96 rounded-card" />}>
      <Detail params={params} />
    </Suspense>
  );
}

async function Detail({ params }: Pick<PageProps<"/safety/[id]">, "params">) {
  const [{ id }, me] = await Promise.all([params, getMe()]);
  if (!can(me.roles, "safety.handle")) return <NoAccess title={t.safety.noAccessTitle} body={t.safety.noAccessBody} />;
  const incident = await attempt(() => getIncident(id));
  if (!incident.data) {
    return (
      <Card>
        <ErrorState
          message={incident.error.code === "NOT_FOUND" ? t.safety.notFound : incident.error.friendly}
          action={
            <Link href="/safety" className={cls.btnSecondary}>
              {t.safety.back}
            </Link>
          }
        />
      </Card>
    );
  }
  return <IncidentView key={id} incident={incident.data} myName={me.fullName} />;
}
