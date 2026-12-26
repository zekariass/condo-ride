"use client";

import { usePathname } from "next/navigation";

import type { Language } from "@/lib/shared-trip";

/** The same page in the other language. A full page load, because `<html lang>` and all words change. */
export function LanguageLink({ to, label, className }: { to: Language; label: string; className: string }) {
  const rest = usePathname().replace(/^\/(en|am)(?=\/|$)/, "");
  return (
    <a href={`/${to}${rest}`} lang={to} hrefLang={to} className={className}>
      {label}
    </a>
  );
}
