import type { Metadata } from "next";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { ProgrammeError } from "@/components/rewards/not-found";
import { Crumbs } from "@/components/rewards/parts";
import { ProgrammeFormView } from "@/components/rewards/programme-form";
import { Skeleton } from "@/components/ui";
import { getMe, getNow, getRewardProgramme, listRoutes } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { inputMinor } from "@/lib/money";
import { addisDay } from "@/lib/payments";
import { formOf } from "@/lib/rewards";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

const r = t.rewards;

export const metadata: Metadata = { title: "Change the draft" };

/** A12b · A draft that nobody was asked to approve. */
export default function EditProgrammePage({ params }: PageProps<"/rewards/[id]/edit">) {
  return (
    <Suspense fallback={<Skeleton className="h-96 rounded-card" />}>
      <Edit params={params} />
    </Suspense>
  );
}

async function Edit({ params }: Pick<PageProps<"/rewards/[id]/edit">, "params">) {
  const [{ id }, me] = await Promise.all([params, getMe()]);
  if (!can(me.roles, "rewards.manage")) return <NoAccess title={r.noAccessTitle} body={r.noAccessBody} />;
  const [detail, routes] = await Promise.all([attempt(() => getRewardProgramme(id)), attempt(() => listRoutes())]);
  if (!detail.data) return <ProgrammeError error={detail.error} />;
  const p = detail.data.programme;
  if (p.status !== "DRAFT" || p.waitingForApproval) return <NoAccess title={p.nameEn} body={r.form.locked} />;
  // Routes of the programme stay choosable, also when they were retired since.
  const known = [...p.routes, ...(routes.data ?? []).filter((x) => x.status !== "RETIRED")];
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{r.form.editTitle}</h1>
        <Crumbs audience={p.audience} name={`${r.forWhom[p.audience]} · ${p.nameEn}`} />
      </header>
      <ProgrammeFormView
        key={p.version}
        initial={formOf(p, inputMinor)}
        editing={{ id: p.id, version: p.version }}
        routes={known.filter((x, i) => known.findIndex((y) => y.id === x.id) === i).map(({ id, code, nameEn }) => ({ id, code, nameEn }))}
        routesFailed={!routes.data}
        today={addisDay(await getNow())}
      />
    </section>
  );
}
