import type { Metadata } from "next";
import { Suspense } from "react";

import { NewRouteForm } from "@/components/routes/new-route-form";
import { Card, EmptyState, ErrorState, Skeleton } from "@/components/ui";
import { listCommunities } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "New route" };

export default function NewRoutePage() {
  return (
    <Card className="max-w-2xl p-6">
      <header className="mb-5 flex flex-col gap-1">
        <h2 className="text-base font-bold">{t.routes.create.title}</h2>
        <p className="text-[13px] text-muted">{t.routes.create.subtitle}</p>
      </header>
      <Suspense
        fallback={
          <div className="flex flex-col gap-4" aria-busy="true">
            <Skeleton className="h-16" />
            <Skeleton className="h-16" />
            <Skeleton className="h-16" />
          </div>
        }
      >
        <Form />
      </Suspense>
    </Card>
  );
}

async function Form() {
  const res = await attempt(listCommunities);
  if (res.error) return <ErrorState message={res.error.friendly} />;
  if (res.data.length === 0) return <EmptyState message={t.routes.create.noCommunities} />;
  return <NewRouteForm communities={res.data.map((c) => ({ id: c.id, name: `${c.nameEn} · ${c.nameAm}` }))} />;
}
