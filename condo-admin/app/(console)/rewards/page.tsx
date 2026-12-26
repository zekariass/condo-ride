import type { Metadata } from "next";
import { Suspense } from "react";

import { CardGrid, StatCard } from "@/components/payments/parts";
import { ProgrammeList } from "@/components/rewards/programme-list";
import { NoAccess } from "@/components/role-gate";
import { Skeleton } from "@/components/ui";
import { getMe, getNow, getRewardSummary, listRewardProgrammes } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import type { RewardSummary } from "@/lib/api-types-m7c";
import { formatBirr } from "@/lib/money";
import { addisDay } from "@/lib/payments";
import { share } from "@/lib/rewards";
import { can, rewardAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

const r = t.rewards;

export const metadata: Metadata = { title: "Rewards" };

/** A12 · Programmes for drivers and passengers, and what they cost this month (Figma 106:77). */
export default function RewardsPage({ searchParams }: PageProps<"/rewards">) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{r.title}</h1>
        <p className="text-[13px] text-muted">{r.subtitle}</p>
      </header>
      <Suspense fallback={<Skeleton className="h-60 rounded-card" />}>
        <Programmes searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function Programmes({ searchParams }: Pick<PageProps<"/rewards">, "searchParams">) {
  const [sp, me] = await Promise.all([searchParams, getMe()]);
  if (!can(me.roles, "rewards.read")) return <NoAccess title={r.noAccessTitle} body={r.noAccessBody} />;
  const audience = sp.for === "passengers" ? "PASSENGERS" : "DRIVERS";
  const [summary, list] = await Promise.all([attempt(getRewardSummary), attempt(() => listRewardProgrammes(audience))]);
  return (
    <>
      {summary.data ? <Costs summary={summary.data} /> : <p className="text-[13px] text-muted">{r.cards.failed}</p>}
      <ProgrammeList audience={audience} programmes={list.data ?? []} error={list.error?.friendly ?? null} access={rewardAccess(me.roles)} today={addisDay(await getNow())} />
    </>
  );
}

function Costs({ summary: s }: { summary: RewardSummary }) {
  const c = r.cards;
  const all = s.commission.amountMinor;
  return (
    <CardGrid>
      <StatCard label={c.commission} value={formatBirr(all)} sub={c.commissionSub} />
      <StatCard label={c.drivers} value={formatBirr(s.driverRewards.amountMinor)} sub={c.driversSub} />
      <StatCard label={c.passengers} value={formatBirr(s.passengerCredit.amountMinor)} sub={c.passengersSub} />
      <StatCard label={c.left} value={formatBirr(s.left.amountMinor)} sub={all > 0 ? c.leftSub(share(s.left.amountMinor, all)) : c.nothing} tone={s.left.amountMinor < 0 ? "danger" : "plain"} />
    </CardGrid>
  );
}
