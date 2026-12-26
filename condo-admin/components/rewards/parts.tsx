import Link from "next/link";

import { Pill } from "@/components/verification/badges";
import type { RewardProgramme } from "@/lib/api-types-m7c";
import { stateOf } from "@/lib/rewards";
import { t } from "@/lib/strings";

import { STATE_TONE } from "./text";

const r = t.rewards;

/** @param today in Addis Ababa */
export function StatePill({ programme, today }: { programme: RewardProgramme; today: string }) {
  const state = stateOf(programme, today);
  return (
    <Pill tone={STATE_TONE[state]} dot={false}>
      {r.state[state]}
    </Pill>
  );
}

export const listHref = (audience: RewardProgramme["audience"]) => (audience === "PASSENGERS" ? "/rewards?for=passengers" : "/rewards");

export function Crumbs({ audience, name }: { audience: RewardProgramme["audience"]; name: string }) {
  return (
    <nav aria-label={r.crumbs} className="flex flex-wrap gap-x-2 text-[13px] text-muted">
      <Link href={listHref(audience)} className="hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
        {r.title}
      </Link>
      <span aria-hidden>›</span>
      <span aria-current="page">{name}</span>
    </nav>
  );
}

export function BudgetBar({ percent, warn }: { percent: number; warn: boolean }) {
  return (
    <div className="h-2 overflow-hidden rounded-full bg-line" aria-hidden>
      <div className={`h-full rounded-full ${warn ? "bg-amber" : "bg-teal"}`} style={{ width: `${Math.min(100, Math.max(0, percent))}%` }} />
    </div>
  );
}
