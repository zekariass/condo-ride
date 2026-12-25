import { ChevronLeft } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { PlaceEditor } from "@/components/places/place-editor";
import { Card, ErrorState, Skeleton } from "@/components/ui";
import { listCommunities } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "New place" };

/** A04a in create mode. `?name=` prefills the English name (the route editor's "create a new place" link). */
export default function NewPlacePage({ searchParams }: PageProps<"/places/new">) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <Link href="/places" className="inline-flex items-center gap-0.5 text-xs font-semibold text-teal hover:text-teal-dark">
          <ChevronLeft size={14} aria-hidden />
          {t.places.backToList}
        </Link>
        <h1 className="text-2xl font-bold tracking-tight">{t.places.newPlace}</h1>
        <p className="text-[13px] text-muted">{t.places.details.createHint}</p>
      </header>
      <Suspense fallback={<EditorSkeleton />}>
        <Form searchParams={searchParams} />
      </Suspense>
    </section>
  );
}

async function Form({ searchParams }: { searchParams: PageProps<"/places/new">["searchParams"] }) {
  const [sp, communities] = await Promise.all([searchParams, attempt(listCommunities)]);
  if (communities.error) return <Card><ErrorState message={communities.error.friendly} /></Card>;
  const name = Array.isArray(sp.name) ? sp.name[0] : sp.name;
  return (
    <PlaceEditor
      mode="create"
      initialName={name?.slice(0, 120)}
      communities={communities.data.map((c) => ({ id: c.id, name: `${c.nameEn} · ${c.nameAm}` }))}
    />
  );
}

function EditorSkeleton() {
  return (
    <div className="flex flex-col gap-4 xl:flex-row" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Card className="flex flex-col gap-3.5 p-5 xl:w-95">
        {Array.from({ length: 7 }, (_, i) => (
          <Skeleton key={i} className="h-15" />
        ))}
      </Card>
      <Card className="flex-1 p-3">
        <Skeleton className="h-105" />
      </Card>
    </div>
  );
}
