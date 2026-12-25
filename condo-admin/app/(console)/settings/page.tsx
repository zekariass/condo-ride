import { ChevronRight, KeyRound, Users } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";

import { Card } from "@/components/ui";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Settings" };

/** Settings index: staff management (Platform admin) and the signed-in person's password. */
export default function SettingsPage() {
  const s = t.settings;
  const links = [
    { href: "/settings/staff", icon: Users, title: s.staffCard, sub: s.staffSub },
    { href: "/password", icon: KeyRound, title: s.passwordCard, sub: s.passwordSub },
  ];
  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{s.title}</h1>
        <p className="text-[13px] text-muted">{s.subtitle}</p>
      </header>
      <div className="grid gap-4 md:grid-cols-2">
        {links.map(({ href, icon: Icon, title, sub }) => (
          <Link key={href} href={href} className="group rounded-card focus-visible:outline-2 focus-visible:outline-teal">
            <Card className="flex items-center gap-3 p-4 transition-colors group-hover:bg-canvas/50">
              <span className="flex size-10 items-center justify-center rounded-control bg-teal-bg text-teal">
                <Icon size={20} aria-hidden />
              </span>
              <span className="flex flex-1 flex-col">
                <span className="text-sm font-semibold">{title}</span>
                <span className="text-xs text-muted">{sub}</span>
              </span>
              <ChevronRight size={16} className="text-muted" aria-hidden />
            </Card>
          </Link>
        ))}
      </div>
    </section>
  );
}
