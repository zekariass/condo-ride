import { ChevronRight, KeyRound, ScrollText, ShieldCheck, SlidersHorizontal, Users } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { Card, Skeleton } from "@/components/ui";
import { getMe } from "@/lib/admin-api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Settings" };

const s = t.settings;

/** Settings index: what the person's roles let them open, and their own password. */
export default function SettingsIndexPage() {
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{s.title}</h1>
        <p className="text-[13px] text-muted">{s.subtitle}</p>
      </header>
      <div className="grid gap-4 md:grid-cols-2">
        <Suspense fallback={<Skeleton className="h-19 rounded-card bg-white" />}>
          <Links />
        </Suspense>
      </div>
    </section>
  );
}

async function Links() {
  const { roles } = await getMe();
  const links = [
    { href: "/settings/staff", icon: Users, title: s.staffCard, sub: s.staffSub, shown: can(roles, "staff.manage") },
    { href: "/settings/rules", icon: SlidersHorizontal, title: s.rulesCard, sub: s.rulesSub, shown: can(roles, "rules.read") },
    { href: "/settings/audit-log", icon: ScrollText, title: s.auditCard, sub: s.auditSub, shown: can(roles, "audit.read") },
    { href: "/settings/data-protection", icon: ShieldCheck, title: s.dataCard, sub: can(roles, "breaches.manage") ? s.dataSub : s.dataSubRequests, shown: can(roles, "dataRequests.handle") },
    { href: "/password", icon: KeyRound, title: s.passwordCard, sub: s.passwordSub, shown: true },
  ];
  return links
    .filter((link) => link.shown)
    .map(({ href, icon: Icon, title, sub }) => (
      <Link key={href} href={href} className="group rounded-card focus-visible:outline-2 focus-visible:outline-teal">
        <Card className="flex h-full items-center gap-3 p-4 transition-colors group-hover:bg-canvas/50">
          <span className="flex size-10 shrink-0 items-center justify-center rounded-control bg-teal-bg text-teal">
            <Icon size={20} aria-hidden />
          </span>
          <span className="flex flex-1 flex-col">
            <span className="text-sm font-semibold">{title}</span>
            <span className="text-xs text-muted">{sub}</span>
          </span>
          <ChevronRight size={16} className="text-muted" aria-hidden />
        </Card>
      </Link>
    ));
}
