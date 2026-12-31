import { Globe } from "lucide-react";
import Link from "next/link";

import { CONTENT, languagePath } from "@/lib/content";
import type { Language } from "@/lib/shared-trip";

import { LanguageLink } from "./language-link";
import { Logo } from "./logo";
import { PhoneMenu } from "./phone-menu";

/** W01 header on teal; on a phone the section links are in a menu. */
export function SiteHeader({ language }: { language: Language }) {
  const m = CONTENT[language];
  const start = languagePath(language, "");
  const links = [
    { href: `${start}#how`, label: m.nav.how },
    { href: languagePath(language, "/routes"), label: m.nav.routes },
    { href: languagePath(language, "/drive"), label: m.nav.drive },
    { href: `${start}#safety`, label: m.nav.safety },
    { href: `${start}#questions`, label: m.nav.questions },
  ];
  return (
    <header className="bg-teal">
      <div className="mx-auto flex h-20 max-w-6xl items-center justify-between gap-3 px-6">
        <Link href={start} aria-label={m.home}>
          <Logo on="teal" />
        </Link>
        <nav aria-label={m.menu} className="hidden gap-8 text-sm font-medium text-white/90 lg:flex">
          {links.map((link) => (
            <Link key={link.href} href={link.href} className="hover:text-white hover:underline">
              {link.label}
            </Link>
          ))}
        </nav>
        <div className="flex items-center gap-1 sm:gap-3">
          <span className="flex items-center gap-1.5 text-white">
            <Globe aria-hidden className="hidden size-4 sm:block" />
            <LanguageLink to={language === "en" ? "am" : "en"} label={m.otherLanguage} className="px-1 py-2.5 text-sm font-semibold hover:underline" />
          </span>
          <a href="#get-the-app" className="hidden rounded-control bg-amber px-5 py-2.5 text-sm font-semibold text-ink transition-colors hover:bg-amber-light sm:block">
            {m.app.get}
          </a>
          <PhoneMenu label={m.menu} links={links} />
        </div>
      </div>
    </header>
  );
}
