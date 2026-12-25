import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { FarePanel } from "@/components/pricing/fare-panel";
import { NoAccess } from "@/components/role-gate";
import { RouteViews } from "@/components/routes/route-views";
import { Card, cls, EmptyState, ErrorState, Skeleton, StatusBadge } from "@/components/ui";
import { getMe, getNow, getRoute, listFareTables, previewFares } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { CATEGORY_CODES, type FarePreview, type FarePreviewRequest, type FareTable } from "@/lib/api-types-m3a";
import { inEffectAt, isOpen, newestFirst, phaseOf, startOf } from "@/lib/pricing";
import { can, pricingAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Route pricing" };

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

type Props = PageProps<"/routes/[id]/pricing">;

/** A03b/A03c · Pricing of one route (Figma 72:533 draft, 72:1080 review). */
export default function RoutePricingPage({ params, searchParams }: Props) {
  return (
    <Suspense fallback={<PanelSkeleton />}>
      <Panel params={params} searchParams={searchParams} />
    </Suspense>
  );
}

async function Panel({ params, searchParams }: Props) {
  const [{ id }, sp, me] = await Promise.all([params, searchParams, getMe()]);
  if (!can(me.roles, "pricing.read")) return <NoAccess title={t.pricing.noAccessTitle} body={t.pricing.noAccessBody} />;
  const category = CATEGORY_CODES.find((c) => c === one(sp.category)) ?? CATEGORY_CODES[0];
  const [route, tables] = await Promise.all([attempt(() => getRoute(id)), attempt(() => listFareTables({ routeId: id, categoryCode: category }))]);
  const error = route.error ?? tables.error;
  if (error) {
    return (
      <Card>
        <ErrorState
          message={route.error?.code === "NOT_FOUND" ? t.routes.notFound : error.friendly}
          action={
            <Link href="/routes" className={cls.btnSecondary}>
              {t.routes.title}
            </Link>
          }
        />
      </Card>
    );
  }

  const r = route.data!;
  const list = tables.data!;
  const now = await getNow();
  // The version in the URL, else the change being worked on, else what is live, else the newest.
  const selected = list.find((x) => x.id === one(sp.version)) ?? newestFirst(list).find(isOpen) ?? inEffectAt(list, now) ?? newestFirst(list)[0];

  const header = (
    <header className="flex flex-wrap items-center gap-2">
      <h2 className="min-w-0 flex-1 basis-60 text-base font-bold">
        {r.code} · {r.nameEn}
        <span className="block text-xs font-normal text-muted" lang="am">
          {r.nameAm}
        </span>
      </h2>
      <StatusBadge status={r.status} />
      <RouteViews routeId={r.id} current="pricing" />
    </header>
  );
  if (!r.currentVersion) {
    return (
      <Card className="flex flex-col gap-4 p-5">
        {header}
        <EmptyState message={t.pricing.fares.noVersion} />
      </Card>
    );
  }

  const { error: previewError, ...previews } = await loadPreviews(r.id, category, selected, now);

  return (
    <Card className="flex flex-col gap-4 p-5">
      {header}
      <FarePanel
        key={`${r.id}:${category}`}
        route={{
          id: r.id,
          code: r.code,
          nameEn: r.nameEn,
          stops: r.locations.map((l) => ({ seq: l.seq, placeId: l.placeId, nameEn: l.place.nameEn, pickupAllowed: l.pickupAllowed, dropoffAllowed: l.dropoffAllowed })),
        }}
        category={category}
        tables={list}
        selectedId={selected?.id ?? null}
        now={now}
        access={pricingAccess(me.id, me.roles)}
        previewError={previewError}
        previews={previews}
      />
    </Card>
  );
}

type Previews = { now: FarePreview | null; base: FarePreview | null; selected: FarePreview | null; error: string | null };

/** Prices now, prices when the selected change would start, and prices with the selected version. */
async function loadPreviews(routeId: string, categoryCode: string, selected: FareTable | undefined, now: number): Promise<Previews> {
  const preview = (extra: Partial<FarePreviewRequest> = {}) => attempt(() => previewFares({ routeId, categoryCode, ...extra }));
  const phase = selected && phaseOf(selected, now);
  const open = phase === "DRAFT" || phase === "PENDING";
  const start = selected ? startOf(selected, now) : now;
  // A change that starts later is compared with what will be in effect at that moment.
  const at = start > now ? new Date(start).toISOString() : undefined;
  const [current, base, chosen] = await Promise.all([
    preview(),
    open && at ? preview({ at }) : null,
    open ? preview({ at, draftFareTableId: selected!.id }) : phase === "SCHEDULED" ? preview({ at }) : null,
  ]);
  // "No price rule yet" is an expected answer that the panel explains; anything else is a failure to show.
  const failed = [current, base, chosen].find((x) => x?.error && x.error.code !== "FARE_NOT_AVAILABLE");
  return { now: current.data, base: base ? base.data : current.data, selected: chosen?.data ?? null, error: failed?.error?.friendly ?? null };
}

function PanelSkeleton() {
  return (
    <Card className="flex flex-col gap-4 p-5">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-9 w-1/2" />
      <Skeleton className="h-8 w-1/3" />
      <Skeleton className="h-24" />
      <Skeleton className="h-80" />
    </Card>
  );
}
