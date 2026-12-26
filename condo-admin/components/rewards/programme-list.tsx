"use client";

import { Gift, Plus } from "lucide-react";
import Link from "next/link";

import { cell, Table, TwoLines } from "@/components/payments/parts";
import { Card, cls, EmptyState, ErrorState } from "@/components/ui";
import { StatusTabs } from "@/components/verification/list-parts";
import { AUDIENCES, type RewardAudience, type RewardProgramme } from "@/lib/api-types-m7c";
import { formatBirr } from "@/lib/money";
import { share } from "@/lib/rewards";
import type { RewardAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

import { listHref, StatePill } from "./parts";
import { goalText, rewardText, runsText } from "./text";

const r = t.rewards;

/** A12 (Figma 106:77). `StatusTabs` takes a function, which a page cannot pass to it. */
export function ProgrammeList({ audience, programmes, error, access, today }: { audience: RewardAudience; programmes: RewardProgramme[]; error: string | null; access: RewardAccess; today: string }) {
  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <StatusTabs label={r.audience.label} current={audience} href={(value) => listHref(value === "PASSENGERS" ? value : "DRIVERS")} tabs={AUDIENCES.map((value) => ({ value, label: r.audience[value] }))} />
        {access.manage ? (
          <Link href={`/rewards/new?for=${audience.toLowerCase()}`} className={cls.btnPrimary}>
            <Plus size={16} aria-hidden />
            {r.create}
          </Link>
        ) : null}
      </div>
      <Card className="overflow-hidden">
        {error ? (
          <ErrorState message={error} />
        ) : programmes.length === 0 ? (
          <EmptyState icon={<Gift size={20} aria-hidden />} message={r.empty[audience]} />
        ) : (
          <Table head={[r.col.programme, r.col.goal, r.col.budget, r.col.people[audience], r.col.status]}>
            {programmes.map((p) => {
              const draft = p.status === "DRAFT";
              return (
                <tr key={p.id} className="border-t border-line">
                  <th scope="row" className={`${cell} min-w-44 font-normal`}>
                    <TwoLines
                      top={
                        <Link href={`/rewards/${encodeURIComponent(p.id)}`} className="hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
                          {p.nameEn}
                        </Link>
                      }
                      sub={runsText(p)}
                    />
                  </th>
                  <td className={`${cell} min-w-52`}>
                    <TwoLines top={goalText(p)} sub={rewardText(p)} />
                  </td>
                  <td className={`${cell} whitespace-nowrap tabular-nums`}>
                    <TwoLines
                      top={draft ? formatBirr(p.budget.amountMinor) : r.of(formatBirr(p.budgetUsed.amountMinor), formatBirr(p.budget.amountMinor))}
                      sub={draft ? r.notStarted : r.used(share(p.budgetUsed.amountMinor, p.budget.amountMinor))}
                    />
                  </td>
                  <td className={`${cell} whitespace-nowrap tabular-nums`}>
                    {draft ? "—" : p.kind === "CASHBACK" ? <TwoLines top={r.rewarded(p.rewarded)} /> : <TwoLines top={r.onTheWay(p.onTheWay)} sub={r.rewarded(p.rewarded)} />}
                  </td>
                  <td className={cell}>
                    <StatePill programme={p} today={today} />
                  </td>
                </tr>
              );
            })}
          </Table>
        )}
      </Card>
    </div>
  );
}
