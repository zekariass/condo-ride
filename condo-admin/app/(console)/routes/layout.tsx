import { Plus } from "lucide-react";
import Link from "next/link";
import { Suspense, type ReactNode } from "react";

import { RouteList } from "@/components/routes/route-list";
import { Card, cls, ErrorState, Skeleton } from "@/components/ui";
import { getMe, listRoutes } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

/** A03 frame (Figma 28:284): header, route list column, then the selected route or the new-route form. */
export default function RoutesLayout({ children }: { children: ReactNode }) {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-1">
          <h1 className="text-2xl font-bold tracking-tight">{t.routes.title}</h1>
          <p className="text-[13px] text-muted">{t.routes.subtitle}</p>
        </div>
        <Suspense fallback={null}>
          <NewRouteLink />
        </Suspense>
      </header>
      <div className="flex flex-col gap-4 xl:flex-row xl:items-start">
        <Card className="w-full shrink-0 p-3 xl:sticky xl:top-6 xl:w-67.5">
          <Suspense fallback={<ListSkeleton />}>
            <Routes />
          </Suspense>
        </Card>
        <div className="min-w-0 flex-1">{children}</div>
      </div>
    </section>
  );
}

/** Only for roles that may change routes: finance roles read them. */
async function NewRouteLink() {
  const me = await attempt(getMe);
  if (!can(me.data?.roles, "routes.manage")) return null;
  return (
    <Link href="/routes/new" className={cls.btnPrimary}>
      <Plus size={16} aria-hidden />
      {t.routes.newRoute}
    </Link>
  );
}

async function Routes() {
  const res = await attempt(() => listRoutes());
  if (res.error) return <ErrorState message={res.error.friendly} />;
  return <RouteList routes={res.data} />;
}

function ListSkeleton() {
  return (
    <div className="flex flex-col gap-1.5" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      {Array.from({ length: 5 }, (_, i) => (
        <Skeleton key={i} className="h-12.5" />
      ))}
    </div>
  );
}
