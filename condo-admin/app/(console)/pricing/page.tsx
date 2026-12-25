import type { Metadata } from "next";
import { Suspense } from "react";

import { Approvals, type Change } from "@/components/pricing/approvals";
import { CommissionRules } from "@/components/pricing/commission-rules";
import { DistanceRules } from "@/components/pricing/distance-rules";
import { FaresOverview } from "@/components/pricing/fares-overview";
import { PricingTabs } from "@/components/pricing/pricing-tabs";
import { scopeName } from "@/components/pricing/text";
import { NoAccess, RoleNote } from "@/components/role-gate";
import { Card, ErrorState, Skeleton } from "@/components/ui";
import { getMe, getNow, listCommissionRules, listDistanceRules, listFareTables, listRoutes } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { isOpen } from "@/lib/pricing";
import { can, pricingAccess } from "@/lib/roles";
import { categoryLabel, t } from "@/lib/strings";

export const metadata: Metadata = { title: "Pricing" };

const TABS = ["approvals", "fares", "distance", "commission"] as const;
type Tab = (typeof TABS)[number];

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

/** A07 · Pricing (Figma 72:77 approvals, 72:3302 distance rules, 72:3608 commission). */
export default function PricingPage({ searchParams }: PageProps<"/pricing">) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{t.pricing.title}</h1>
        <p className="text-[13px] text-muted">{t.pricing.subtitle}</p>
      </header>
      <Suspense fallback={<PricingSkeleton />}>
        <Content searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function Content({ searchParams }: Pick<PageProps<"/pricing">, "searchParams">) {
  const [sp, me] = await Promise.all([searchParams, getMe()]);
  if (!can(me.roles, "pricing.read")) return <NoAccess title={t.pricing.noAccessTitle} body={t.pricing.noAccessBody} />;
  const tab: Tab = TABS.find((x) => x === one(sp.tab)) ?? "approvals";
  const rule = one(sp.rule);
  const access = pricingAccess(me.id, me.roles);
  const [tables, distance, commission, routes] = await Promise.all([
    attempt(() => listFareTables()),
    attempt(listDistanceRules),
    attempt(listCommissionRules),
    attempt(() => listRoutes()),
  ]);
  const error = tables.error ?? distance.error ?? commission.error;
  if (error) {
    return (
      <Card>
        <ErrorState message={error.friendly} />
      </Card>
    );
  }

  const now = await getNow();
  const routeOptions = (routes.data ?? []).map((r) => ({ id: r.id, code: r.code, nameEn: r.nameEn }));
  const n = t.pricing.approvals;
  const changes: Change[] = [
    ...tables.data!.filter(isOpen).map((r) => ({
      rule: r,
      name: n.fares(r.routeCode, categoryLabel(r.categoryCode)),
      href: `/routes/${encodeURIComponent(r.routeId)}/pricing?category=${encodeURIComponent(r.categoryCode)}&version=${encodeURIComponent(r.id)}`,
    })),
    ...distance.data!.filter(isOpen).map((r) => ({ rule: r, name: n.distance(categoryLabel(r.categoryCode)), href: `/pricing?tab=distance&rule=${encodeURIComponent(r.id)}` })),
    ...commission.data!.filter(isOpen).map((r) => ({ rule: r, name: n.commission(scopeName(r, routeOptions)), href: `/pricing?tab=commission&rule=${encodeURIComponent(r.id)}` })),
  ];
  const waiting = changes.filter((c) => c.rule.status === "PENDING_APPROVAL").length;
  const labels = t.pricing.tabs;

  return (
    <div className="flex flex-col gap-4">
      <PricingTabs
        tabs={TABS.map((value) => ({ value, label: labels[value], count: value === "approvals" ? waiting : undefined }))}
        current={tab}
      />
      {!access.edit && !access.approve ? <RoleNote title={t.pricing.readOnlyTitle} body={t.pricing.readOnlyBody(access.myRoles)} /> : null}
      {tab === "approvals" ? <Approvals changes={changes} now={now} access={access} /> : null}
      {tab === "fares" ? (
        routes.error ? (
          <Card>
            <ErrorState message={routes.error.friendly} />
          </Card>
        ) : (
          <FaresOverview routes={routes.data} tables={tables.data!} now={now} />
        )
      ) : null}
      {tab === "distance" ? <DistanceRules rules={distance.data!} openId={rule} now={now} access={access} /> : null}
      {tab === "commission" ? <CommissionRules rules={commission.data!} routes={routeOptions} openId={rule} now={now} access={access} /> : null}
    </div>
  );
}

function PricingSkeleton() {
  return (
    <div className="flex flex-col gap-4" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-8 w-1/2" />
      <Skeleton className="h-52 rounded-card" />
      <Skeleton className="h-52 rounded-card" />
    </div>
  );
}
