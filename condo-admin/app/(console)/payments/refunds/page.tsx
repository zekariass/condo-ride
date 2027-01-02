import type { Metadata } from "next";

import { StatCard } from "@/components/payments/parts";
import { Refunds } from "@/components/payments/refunds";
import { PaymentsPage } from "@/components/payments/shell";
import { getNow, getRefundSummary, listRefunds } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { REFUND_FILTERS, type RefundSummary } from "@/lib/api-types-m4";
import { formatAddisDate } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { daysBetween } from "@/lib/payments";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Refunds" };

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

/** A08e · Money that goes back to passengers (Figma 164:333). */
export default function PaymentRefundsPage({ searchParams }: PageProps<"/payments/refunds">) {
  return (
    <PaymentsPage tab="refunds">
      {async (access) => {
        const sp = await searchParams;
        const filter = REFUND_FILTERS.find((x) => x === one(sp.status)) ?? "TO_SEND";
        const query = one(sp.query)?.slice(0, 100) ?? "";
        const [summary, page, now] = await Promise.all([attempt(getRefundSummary), attempt(() => listRefunds({ status: filter, query: query || undefined, limit: 25 })), getNow()]);
        return (
          <>
            {summary.data ? <SummaryCards summary={summary.data} now={now} /> : null}
            <Refunds filter={filter} query={query} initial={page.data ?? null} error={page.error?.friendly ?? null} approvalAbove={summary.data?.approvalAbove.amountMinor ?? null} access={access} />
          </>
        );
      }}
    </PaymentsPage>
  );
}

/** Longer than this is too long for somebody to wait for their money. */
const LONG_WAIT_DAYS = 3;

function SummaryCards({ summary: s, now }: { summary: RefundSummary; now: number }) {
  const c = t.payments.refunds.cards;
  const days = s.waitingSince ? daysBetween(Date.parse(s.waitingSince), now) : null;
  return (
    <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
      <StatCard label={c.toSend} value={formatBirr(s.amountToSend.amountMinor)} sub={c.refunds(s.toSend)} />
      <StatCard
        label={c.longest}
        value={days === null ? "—" : c.days(days)}
        sub={s.waitingSince ? c.since(formatAddisDate(s.waitingSince)) : c.nobody}
        tone={days !== null && days >= LONG_WAIT_DAYS ? "danger" : "plain"}
      />
      <StatCard label={c.sent} value={formatBirr(s.amountSentThisMonth.amountMinor)} sub={c.refunds(s.sentThisMonth)} />
    </div>
  );
}
