import type { Metadata } from "next";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { ProgrammeFormView } from "@/components/rewards/programme-form";
import { Skeleton } from "@/components/ui";
import { getMe, getNow, listRoutes } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { addisDay } from "@/lib/payments";
import { emptyForm } from "@/lib/rewards";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

const r = t.rewards;

export const metadata: Metadata = { title: "New programme" };

/** A12b · A new draft (Figma 106:601). */
export default function NewProgrammePage({ searchParams }: PageProps<"/rewards/new">) {
  return (
    <section className="flex flex-col gap-5">
      <Suspense fallback={<Skeleton className="h-96 rounded-card" />}>
        <New searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function New({ searchParams }: Pick<PageProps<"/rewards/new">, "searchParams">) {
  const [sp, me] = await Promise.all([searchParams, getMe()]);
  if (!can(me.roles, "rewards.manage")) return <NoAccess title={r.noAccessTitle} body={r.noAccessBody} />;
  const audience = sp.for === "passengers" ? "PASSENGERS" : "DRIVERS";
  const routes = await attempt(() => listRoutes());
  const today = addisDay(await getNow());
  return (
    <>
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{r.form.newTitle}</h1>
        <p className="text-[13px] text-muted">
          {r.forWhom[audience]}. {r.form.newSub}
        </p>
      </header>
      <ProgrammeFormView
        key={audience}
        initial={emptyForm(audience === "PASSENGERS" ? "CASHBACK" : "CASH_REWARD", today)}
        routes={(routes.data ?? []).filter((x) => x.status !== "RETIRED").map(({ id, code, nameEn }) => ({ id, code, nameEn }))}
        routesFailed={!routes.data}
        today={today}
      />
    </>
  );
}
