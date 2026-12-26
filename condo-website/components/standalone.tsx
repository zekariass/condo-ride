import type { ReactNode } from "react";

import { Logo } from "@/components/logo";
import type { Language } from "@/lib/shared-trip";

/** Pages without header and footer, made for a phone: a shared trip and the way back from a payment. */
export function Frame({ lang, action, children }: { lang: Language; action?: ReactNode; children: ReactNode }) {
  return (
    <div lang={lang} className="mx-auto flex w-full max-w-md flex-col gap-4 px-5 pt-4 pb-10">
      <header className="flex min-h-11 items-center justify-between">
        <Logo tone="dark" />
        {action}
      </header>
      {children}
    </div>
  );
}

export function LanguageButton({ language, label, onChange }: { language: Language; label: string; onChange: (next: Language) => void }) {
  const other = language === "en" ? "am" : "en";
  return (
    <button type="button" lang={other} className="rounded-control px-3 py-2 text-sm font-semibold text-teal" onClick={() => onChange(other)}>
      {label}
    </button>
  );
}

export function Card({ children }: { children: ReactNode }) {
  return <section className="flex flex-col gap-3 rounded-card bg-white p-4">{children}</section>;
}
