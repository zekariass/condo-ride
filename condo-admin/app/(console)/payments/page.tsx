import type { Metadata } from "next";

import { Balances } from "@/components/payments/balances";
import { CardGrid, StatCard } from "@/components/payments/parts";
import { PaymentsPage } from "@/components/payments/shell";
import { getCashLimits, getFinanceSummary, listPositions } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { POSITION_FILTERS, type FinanceSummary } from "@/lib/api-types-m4";
import { formatBirr } from "@/lib/money";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Payments" };

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

/** A08 · Driver balances (Figma 83:77). */
export default function PaymentsBalancesPage({ searchParams }: PageProps<"/payments">) {
  return (
    <PaymentsPage tab="balances">
      {async (access) => {
        const sp = await searchParams;
        const filter = POSITION_FILTERS.find((x) => x === one(sp.status)) ?? "OWING";
        const query = one(sp.query)?.slice(0, 100) ?? "";
        const [summary, page, limits] = await Promise.all([
          attempt(getFinanceSummary),
          attempt(() => listPositions({ status: filter, query: query || undefined, limit: 25 })),
          access.finance ? attempt(getCashLimits) : null,
        ]);
        return (
          <>
            {summary.data ? <SummaryCards summary={summary.data} warningAtPercent={limits?.data?.warningAtPercent} /> : null}
            <Balances
              filter={filter}
              query={query}
              initial={page.data ? { ...page.data, items: page.data.items.map((x) => ({ ...x, id: x.driver.id })) } : null}
              error={page.error?.friendly ?? null}
            />
          </>
        );
      }}
    </PaymentsPage>
  );
}

/** `warningAtPercent` comes with the limits, which only finance roles may read. */
function SummaryCards({ summary: s, warningAtPercent }: { summary: FinanceSummary; warningAtPercent?: number }) {
  const c = t.payments.cards;
  return (
    <CardGrid>
      <StatCard label={c.owed} value={formatBirr(s.outstanding.amountMinor)} sub={c.owedBy(s.driversOwing)} />
      <StatCard label={c.paused} value={t.payments.drivers(s.driversRestricted)} sub={c.pausedSub} tone={s.driversRestricted ? "danger" : "plain"} />
      <StatCard label={c.near} value={t.payments.drivers(s.driversNearLimit)} sub={warningAtPercent ? c.nearFrom(warningAtPercent) : c.nearSub} tone={s.driversNearLimit ? "warning" : "plain"} />
      <StatCard label={c.paid} value={formatBirr(s.settledThisMonth.amountMinor)} sub={c.paidSub(formatBirr(s.commissionThisMonth.amountMinor))} />
    </CardGrid>
  );
}
