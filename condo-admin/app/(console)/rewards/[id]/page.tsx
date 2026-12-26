import type { Metadata } from "next";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { ProgrammeError } from "@/components/rewards/not-found";
import { ProgrammeView } from "@/components/rewards/programme-view";
import { Skeleton } from "@/components/ui";
import { getMe, getNow, getRewardProgramme, listGivenRewards } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { addisDay } from "@/lib/payments";
import { can, rewardAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Reward programme" };

/** A12a · One programme and who received something from it (Figma 106:337). */
export default function ProgrammePage({ params }: PageProps<"/rewards/[id]">) {
  return (
    <Suspense fallback={<Skeleton className="h-96 rounded-card" />}>
      <Detail params={params} />
    </Suspense>
  );
}

async function Detail({ params }: Pick<PageProps<"/rewards/[id]">, "params">) {
  const [{ id }, me] = await Promise.all([params, getMe()]);
  if (!can(me.roles, "rewards.read")) return <NoAccess title={t.rewards.noAccessTitle} body={t.rewards.noAccessBody} />;
  const [detail, given] = await Promise.all([attempt(() => getRewardProgramme(id)), attempt(() => listGivenRewards(id))]);
  if (!detail.data) return <ProgrammeError error={detail.error} />;
  return <ProgrammeView key={id} detail={detail.data} given={given.data} givenError={given.error?.friendly ?? null} access={rewardAccess(me.roles)} today={addisDay(await getNow())} />;
}
