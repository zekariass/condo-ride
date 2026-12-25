import { CheckCircle2, ChevronLeft } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { AliasesEditor } from "@/components/places/aliases-editor";
import { PickupBadge, PlaceStatusBadge, PlaceTypeBadge } from "@/components/places/place-badges";
import { PlaceEditor } from "@/components/places/place-editor";
import { PickupPanel } from "@/components/places/pickup-panel";
import { Banner, Card, cls, ErrorState, Skeleton } from "@/components/ui";
import { getPlace, listCommunities } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Place" };

/** A04a · Place detail / edit (Figma 50:64; states 51:64, 51:89, 51:109). */
export default function PlacePage({ params, searchParams }: PageProps<"/places/[id]">) {
  return (
    <Suspense fallback={<DetailSkeleton />}>
      <Detail params={params} searchParams={searchParams} />
    </Suspense>
  );
}

async function Detail({ params, searchParams }: Pick<PageProps<"/places/[id]">, "params" | "searchParams">) {
  const [{ id }, sp] = await Promise.all([params, searchParams]);
  const [place, communities] = await Promise.all([attempt(() => getPlace(id)), attempt(listCommunities)]);

  if (place.error) {
    return (
      <Card>
        <ErrorState
          message={place.error.code === "NOT_FOUND" ? t.places.notFound : place.error.friendly}
          action={
            <Link href="/places" className={cls.btnSecondary}>
              {t.places.title}
            </Link>
          }
        />
      </Card>
    );
  }

  const p = place.data;
  const community = communities.data?.find((c) => c.id === p.communityId);
  return (
    // Keyed by place so client state never carries over from one place to the next.
    <section key={p.id} className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <Link href="/places" className="inline-flex items-center gap-0.5 text-xs font-semibold text-teal hover:text-teal-dark">
          <ChevronLeft size={14} aria-hidden />
          {t.places.backToList}
        </Link>
        <div className="flex flex-wrap items-center gap-2">
          <h1 className="text-2xl font-bold tracking-tight">{p.nameEn}</h1>
          <PlaceTypeBadge type={p.type} />
          <PlaceStatusBadge status={p.status} />
          <PickupBadge place={p} />
        </div>
        <p className="text-[13px] text-muted">
          <span lang="am">{p.nameAm}</span>
          {community ? ` · ${community.nameEn}` : ""}
          {p.subcity ? ` · ${p.subcity}` : ""}
          {p.woreda ? ` · Woreda ${p.woreda}` : ""}
        </p>
      </header>
      {sp.created ? (
        <Banner tone="success">
          <CheckCircle2 size={18} className="mt-px shrink-0" aria-hidden />
          <span>{t.places.created}</span>
        </Banner>
      ) : null}
      <div className="flex flex-col gap-4 xl:flex-row xl:items-start">
        <PlaceEditor mode="edit" place={p} communities={(communities.data ?? []).map((c) => ({ id: c.id, name: `${c.nameEn} · ${c.nameAm}` }))} />
        <div className="flex w-full shrink-0 flex-col gap-4 xl:w-90">
          <PickupPanel place={p} />
          <AliasesEditor mode="remote" placeId={p.id} aliases={p.aliases} />
        </div>
      </div>
    </section>
  );
}

function DetailSkeleton() {
  return (
    <div className="flex flex-col gap-5" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-14 w-1/3" />
      <div className="flex flex-col gap-4 xl:flex-row">
        <Skeleton className="h-150 flex-1 rounded-card" />
        <div className="flex flex-col gap-4 xl:w-90">
          <Skeleton className="h-80 rounded-card" />
          <Skeleton className="h-60 rounded-card" />
        </div>
      </div>
    </div>
  );
}
