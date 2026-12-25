import type { Metadata } from "next";
import Link from "next/link";
import { Suspense, type ReactNode } from "react";

import { RoutePricingSummary } from "@/components/pricing/route-summary";
import { RoleNote } from "@/components/role-gate";
import { RouteEditor } from "@/components/routes/route-editor";
import { ReverseRouteForm, RouteDetailsForm, RouteStatusActions } from "@/components/routes/route-settings";
import { RouteViews } from "@/components/routes/route-views";
import { ServiceHoursEditor } from "@/components/routes/service-hours";
import { Card, cls, DirectionBadge, ErrorState, Skeleton, StatusBadge } from "@/components/ui";
import { getMe, getRoute, listCommunities, listRoutes, listRouteVersions } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import type { RouteVersion } from "@/lib/api-types";
import { formatAddisDateTime, formatDuration, formatKm } from "@/lib/format";
import { can, describeRoles, rolesNeeded } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Route" };

/** A03 · Routes & stops editor for one route (Figma 28:445 map editor, 28:607 route settings). */
export default function RoutePage({ params }: PageProps<"/routes/[id]">) {
  return (
    <Suspense fallback={<DetailSkeleton />}>
      <Detail params={params} />
    </Suspense>
  );
}

function Panel({ title, aside, children }: { title: string; aside?: ReactNode; children: ReactNode }) {
  return (
    <Card className="flex flex-col gap-3.5 p-5">
      <div className="flex items-center justify-between gap-2">
        <h3 className="text-base font-bold">{title}</h3>
        {aside}
      </div>
      {children}
    </Card>
  );
}

async function Detail({ params }: { params: PageProps<"/routes/[id]">["params"] }) {
  const { id } = await params;
  const [me, route, routes, communities, versions] = await Promise.all([
    getMe(),
    attempt(() => getRoute(id)),
    attempt(() => listRoutes()),
    attempt(listCommunities),
    attempt(() => listRouteVersions(id)),
  ]);

  if (route.error) {
    return (
      <Card>
        <ErrorState
          message={route.error.code === "NOT_FOUND" ? t.routes.notFound : route.error.friendly}
          action={
            <Link href="/routes" className={cls.btnSecondary}>
              {t.routes.title}
            </Link>
          }
        />
      </Card>
    );
  }

  const r = route.data;
  const community = communities.data?.find((c) => c.id === r.originCommunityId);
  const canManage = can(me.roles, "routes.manage");
  const readOnly = r.status === "RETIRED" || !canManage;
  const note = t.routes.readOnly(rolesNeeded("routes.manage"), describeRoles(me.roles));

  return (
    // Keyed by route so client state (unsaved stops, form values) never leaks from one route to the next.
    <div key={r.id} className="flex flex-col gap-4 min-[1400px]:flex-row min-[1400px]:items-start">
      <Card className="flex min-w-0 flex-1 flex-col gap-3.5 p-3.5">
        <header className="flex flex-wrap items-center gap-2">
          <h2 className="min-w-0 flex-1 basis-60 text-base font-bold">
            {r.code} · {r.nameEn}
            <span className="block text-xs font-normal text-muted" lang="am">
              {r.nameAm}
              {community ? ` · ${community.nameEn}` : ""}
            </span>
          </h2>
          <DirectionBadge direction={r.directionType} />
          <StatusBadge status={r.status} />
          <RouteViews routeId={r.id} current="stops" />
        </header>
        {canManage ? null : <RoleNote title={note.title} body={note.body} />}
        <RouteEditor route={r} canManage={canManage} />
      </Card>

      <div className="flex w-full shrink-0 flex-col gap-4 min-[1400px]:w-95">
        <Panel title={t.routes.settings.title} aside={<StatusBadge status={r.status} />}>
          {canManage ? <RouteStatusActions route={r} /> : null}
          <RouteDetailsForm route={r} readOnly={readOnly} />
        </Panel>
        <Panel title={t.pricing.title}>
          <Suspense fallback={<Skeleton className="h-32" />}>
            <RoutePricingSummary routeId={r.id} hasStops={!!r.currentVersion} />
          </Suspense>
        </Panel>
        <Panel title={t.routes.reverse.title}>
          {routes.error ? <p className="text-xs text-danger">{routes.error.friendly}</p> : <ReverseRouteForm route={r} routes={routes.data} readOnly={readOnly} />}
        </Panel>
        <Panel title={t.routes.hours.title}>
          <ServiceHoursEditor routeId={r.id} windows={r.serviceWindows} readOnly={readOnly} />
        </Panel>
        <Panel title={t.routes.versions.title}>
          {versions.error ? <p className="text-xs text-danger">{versions.error.friendly}</p> : <VersionList versions={versions.data} />}
        </Panel>
      </div>
    </div>
  );
}

/** GET /admin/v1/routes/{id}/versions, newest first. Versions are immutable; a later effectiveFrom is scheduled. */
function VersionList({ versions }: { versions: RouteVersion[] }) {
  const v = t.routes.versions;
  if (!versions.length) return <p className="text-xs text-muted">{v.empty}</p>;
  const sorted = [...versions].sort((a, z) => z.version - a.version);
  const currentNo = sorted.find((x) => x.current)?.version ?? 0;
  return (
    <ol className="flex flex-col divide-y divide-line">
      {sorted.slice(0, 5).map((ver) => {
        // Newer than the current version means its effectiveFrom is still ahead.
        const scheduled = !ver.current && ver.version > currentNo;
        return (
          <li key={ver.id} className="flex flex-col gap-0.5 py-2 first:pt-0 last:pb-0">
            <div className="flex items-center gap-2 text-[13px]">
              <span className="font-semibold text-ink">{v.version(ver.version)}</span>
              {ver.current ? <span className="rounded-lg bg-teal-bg px-1.5 py-0.5 text-[11px] font-semibold text-teal">{v.current}</span> : null}
              {scheduled ? <span className="rounded-lg bg-amber-light px-1.5 py-0.5 text-[11px] font-semibold text-amber-dark">{v.scheduled}</span> : null}
              {ver.routingSource === "STRAIGHT_LINE" ? (
                <span className="rounded-lg bg-canvas px-1.5 py-0.5 text-[11px] font-semibold text-muted">{t.routes.totals.straightLine}</span>
              ) : null}
            </div>
            <p className="text-xs text-muted">
              {[v.stops(ver.stopCount), formatKm(ver.distanceM), formatDuration(ver.typicalDurationS)].filter(Boolean).join(" · ")}
            </p>
            <p className="text-xs text-muted">{v.effective(formatAddisDateTime(ver.effectiveFrom))}</p>
          </li>
        );
      })}
    </ol>
  );
}

function DetailSkeleton() {
  return (
    <div className="flex flex-col gap-4 min-[1400px]:flex-row" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Card className="flex flex-1 flex-col gap-3.5 p-3.5">
        <Skeleton className="h-9 w-2/3" />
        <Skeleton className="h-115" />
        <Skeleton className="h-10" />
        <Skeleton className="h-40" />
      </Card>
      <div className="flex w-full flex-col gap-4 min-[1400px]:w-95">
        <Skeleton className="h-72 rounded-card" />
        <Skeleton className="h-32 rounded-card" />
        <Skeleton className="h-96 rounded-card" />
      </div>
    </div>
  );
}
