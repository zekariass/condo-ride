import { Plus } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { PlaceBrowser } from "@/components/places/place-browser";
import { Card, cls, Skeleton } from "@/components/ui";
import type { PlaceFilters } from "@/lib/actions/places";
import { listCommunities, searchPlaces } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import type { PlaceStatus, PlaceType } from "@/lib/api-types";
import { PLACE_STATUS_LABEL, PLACE_TYPE_LABEL, t } from "@/lib/strings";

export const metadata: Metadata = { title: "Places" };

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

/** A04 · Places list + map (Figma 49:64). */
export default function PlacesPage({ searchParams }: PageProps<"/places">) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-1">
          <h1 className="text-2xl font-bold tracking-tight">{t.places.title}</h1>
          <p className="text-[13px] text-muted">{t.places.subtitle}</p>
        </div>
        <Link href="/places/new" className={cls.btnPrimary}>
          <Plus size={16} aria-hidden />
          {t.places.newPlace}
        </Link>
      </header>
      <Suspense fallback={<BrowserSkeleton />}>
        <Browser searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function Browser({ searchParams }: { searchParams: PageProps<"/places">["searchParams"] }) {
  const sp = await searchParams;
  const type = one(sp.type) as PlaceType | undefined;
  const status = one(sp.status) as PlaceStatus | undefined;
  const filters: PlaceFilters = {
    query: one(sp.query)?.slice(0, 100) || undefined,
    type: type && type in PLACE_TYPE_LABEL ? type : undefined,
    communityId: one(sp.communityId) || undefined,
    status: status && status in PLACE_STATUS_LABEL ? status : undefined,
  };
  const [page, communities] = await Promise.all([attempt(() => searchPlaces({ ...filters, limit: 20 })), attempt(listCommunities)]);
  return (
    <PlaceBrowser
      filters={filters}
      initial={page.data}
      error={page.error?.friendly ?? null}
      communities={(communities.data ?? []).map((c) => ({ id: c.id, name: c.nameEn }))}
    />
  );
}

function BrowserSkeleton() {
  return (
    <div className="flex flex-col gap-4 xl:flex-row" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Card className="flex w-full flex-col gap-2.5 p-3 xl:w-105">
        <Skeleton className="h-10" />
        <Skeleton className="h-8.5 w-2/3" />
        {Array.from({ length: 7 }, (_, i) => (
          <Skeleton key={i} className="h-13" />
        ))}
      </Card>
      <Card className="flex-1 p-3">
        <Skeleton className="h-130" />
      </Card>
    </div>
  );
}
