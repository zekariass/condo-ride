import type { Metadata } from "next";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { SupportList } from "@/components/support/support-list";
import { Card, ErrorState, Skeleton } from "@/components/ui";
import { getMe, getNow, getSupportSummary, listSupportCases } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import type { SupportQuery } from "@/lib/api-types-m7";
import { can, supportDesks } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Support" };

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);
const known = <T extends string>(values: readonly T[], v: string | undefined) => values.find((x) => x === v);

/** A11 · Requests and reports from users (Figma 102:324). */
export default function SupportPage({ searchParams }: PageProps<"/support">) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{t.support.title}</h1>
        <p className="text-[13px] text-muted">{t.support.subtitle}</p>
      </header>
      <Suspense fallback={<Skeleton className="h-60 rounded-card" />}>
        <List searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function List({ searchParams }: Pick<PageProps<"/support">, "searchParams">) {
  const [sp, me] = await Promise.all([searchParams, getMe()]);
  if (!can(me.roles, "support.handle")) return <NoAccess title={t.support.noAccessTitle} body={t.support.noAccessBody} />;
  const desks = supportDesks(me.roles);
  const filters: SupportQuery = {
    status: known(["OPEN", "ANSWERED", "CLOSED"], one(sp.status)) ?? "OPEN",
    desk: known(desks, one(sp.team)),
    mine: one(sp.mine) === "1",
    query: one(sp.query)?.trim().slice(0, 100) || undefined,
  };
  const [summary, page] = await Promise.all([attempt(getSupportSummary), attempt(() => listSupportCases(filters))]);
  if (!page.data) {
    return (
      <Card>
        <ErrorState message={page.error.friendly} />
      </Card>
    );
  }
  return <SupportList filters={filters} desks={desks} waiting={summary.data?.waiting} page={page.data} now={new Date(await getNow()).toISOString()} />;
}
