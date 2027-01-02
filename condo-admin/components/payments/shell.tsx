import { Suspense, type ReactNode } from "react";

import { NoAccess } from "@/components/role-gate";
import { Card, Skeleton } from "@/components/ui";
import { getFinanceSummary, getMe } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { paymentAccess, type PaymentAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

import { PaymentTabs } from "./payment-tabs";

const TABS = ["balances", "refunds", "approvals", "limits", "checks"] as const;
export type PaymentTab = (typeof TABS)[number];

const allowed = (tab: PaymentTab, access: PaymentAccess) => (tab === "balances" ? access.read : tab === "checks" ? access.checks : access.finance);

/** Title, tabs and role gate of the A08 pages. Only the tabs that the signed-in person may open are there. */
export function PaymentsPage({ tab, children }: { tab: PaymentTab; children: (access: PaymentAccess) => Promise<ReactNode> }) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{t.payments.title}</h1>
        <p className="text-[13px] text-muted">{tab === "refunds" ? t.payments.refunds.subtitle : t.payments.subtitle}</p>
      </header>
      <Suspense fallback={<PaymentsSkeleton />}>
        <Content tab={tab}>{children}</Content>
      </Suspense>
    </section>
  );
}

async function Content({ tab, children }: { tab: PaymentTab; children: (access: PaymentAccess) => Promise<ReactNode> }) {
  const access = paymentAccess((await getMe()).roles);
  const p = t.payments;
  const open = allowed(tab, access);
  const [summary, body] = await Promise.all([access.finance ? attempt(getFinanceSummary) : null, open ? children(access) : null]);
  const tabs = TABS.filter((x) => allowed(x, access)).map((value) => ({ value, label: p.tabs[value], count: value === "approvals" ? summary?.data?.pendingApprovals : value === "refunds" ? summary?.data?.refundsToSend : undefined }));
  return (
    <div className="flex flex-col gap-4">
      {tabs.length ? <PaymentTabs tabs={tabs} current={tab} /> : null}
      {open ? body : access.read || access.checks ? <NoAccess title={p.financeOnlyTitle} body={p.financeOnlyBody} /> : <NoAccess title={p.noAccessTitle} body={p.noAccessBody} />}
    </div>
  );
}

export function PaymentsSkeleton() {
  return (
    <div className="flex flex-col gap-4" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-8 w-1/2" />
      <Card className="flex flex-col gap-2 p-4">
        {Array.from({ length: 8 }, (_, i) => (
          <Skeleton key={i} className="h-11" />
        ))}
      </Card>
    </div>
  );
}
