import Link from "next/link";

import { NAV_ITEMS } from "@/components/nav";
import { Card, EmptyState } from "@/components/ui";
import type { StaffRole } from "@/lib/api-types";
import { can, type Ability } from "@/lib/roles";
import { t } from "@/lib/strings";

/** What opens each section. Sections without an entry are for everybody or have no screen yet. */
const OPENS: [string, Ability[]][] = [
  ["/drivers", ["verification.read"]],
  ["/vehicles", ["verification.read"]],
  ["/safety", ["safety.handle"]],
  ["/support", ["support.handle"]],
  ["/payments", ["payments.read"]],
  ["/pricing", ["pricing.read"]],
  ["/rewards", ["rewards.read"]],
  ["/reports", ["reports.read", "exports.transport", "exports.earnings"]],
];

/** The first page of somebody who does not read the figures: the way to their own work. */
export function Home({ name, roles }: { name: string; roles: readonly StaffRole[] }) {
  const h = t.dashboard.home;
  const items = OPENS.filter(([, needs]) => needs.some((ability) => can(roles, ability))).flatMap(([href]) => NAV_ITEMS.filter((item) => item.href === href));
  return (
    <>
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{h.hello(name.split(" ")[0])}</h1>
        <p className="text-[13px] text-muted">{h.subtitle}</p>
      </header>
      {items.length ? (
        <ul className="grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-3">
          {items.map(({ href, label, icon: Icon, summary }) => (
            <li key={href}>
              <Link href={href} className="flex h-full items-start gap-3.5 rounded-card border border-line bg-white p-4.5 transition-colors hover:border-teal focus-visible:outline-2 focus-visible:outline-teal">
                <span className="flex size-10 shrink-0 items-center justify-center rounded-lg bg-teal-bg text-teal">
                  <Icon size={20} aria-hidden />
                </span>
                <span className="flex flex-col gap-0.5">
                  <span className="text-sm font-semibold">{label}</span>
                  <span className="text-xs text-muted">{summary}</span>
                </span>
              </Link>
            </li>
          ))}
        </ul>
      ) : (
        <Card>
          <EmptyState message={h.nothing} />
        </Card>
      )}
    </>
  );
}
