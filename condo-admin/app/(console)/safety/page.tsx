import type { Metadata } from "next";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { IncidentList } from "@/components/safety/incident-list";
import { Card, ErrorState, Skeleton } from "@/components/ui";
import { getMe, getNow, listIncidents } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Safety" };

/** A10 · Calls for help (Figma 100:77). */
export default function SafetyPage({ searchParams }: PageProps<"/safety">) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{t.safety.title}</h1>
        <p className="text-[13px] text-muted">{t.safety.subtitle}</p>
      </header>
      <Suspense fallback={<Skeleton className="h-60 rounded-card" />}>
        <List searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function List({ searchParams }: Pick<PageProps<"/safety">, "searchParams">) {
  const [{ closed }, me] = await Promise.all([searchParams, getMe()]);
  if (!can(me.roles, "safety.handle")) return <NoAccess title={t.safety.noAccessTitle} body={t.safety.noAccessBody} />;
  const page = await attempt(() => listIncidents(closed === "1"));
  if (!page.data) {
    return (
      <Card>
        <ErrorState message={page.error.friendly} />
      </Card>
    );
  }
  return <IncidentList key={String(closed === "1")} closed={closed === "1"} page={page.data} now={new Date(await getNow()).toISOString()} />;
}
