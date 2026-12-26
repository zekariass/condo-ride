"use client";

/** Shared by the safety desk (A10a) and the support desk (A11a). */
import { Phone } from "lucide-react";
import { useState, useTransition, type ReactNode } from "react";

import { Card } from "@/components/ui";
import type { ActionError } from "@/lib/api";
import { t } from "@/lib/strings";

/** One change at a time; what went wrong stays on the screen until the next try. */
export function useChange() {
  const [error, setError] = useState<ActionError | null>(null);
  const [pending, start] = useTransition();
  const run = (work: () => Promise<{ ok: true } | ActionError>, done?: () => void) => {
    setError(null);
    start(async () => {
      const res = await work().catch((): ActionError => ({ ok: false, code: "NETWORK_ERROR", message: t.safety.noAnswer }));
      if (res.ok) done?.();
      else setError(res);
    });
  };
  return { run, pending, error };
}

export function Panel({ title, children }: { title: string; children: ReactNode }) {
  return (
    <Card className="flex flex-col gap-3.5 p-5">
      <h2 className="text-sm font-bold">{title}</h2>
      {children}
    </Card>
  );
}

export function Rows({ rows }: { rows: [ReactNode, ReactNode][] }) {
  return (
    <dl className="flex flex-col gap-3 text-[13px]">
      {rows.map(([label, value], i) => (
        <div key={i} className="flex gap-4">
          <dt className="w-38 shrink-0 text-muted">{label}</dt>
          <dd className="min-w-0 font-semibold break-words">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

export const Two = ({ top, sub }: { top: string; sub?: string }) => (
  <span className="flex flex-col gap-0.5">
    <span className="font-semibold text-ink">{top}</span>
    {sub ? <span className="text-xs font-normal text-muted">{sub}</span> : null}
  </span>
);

export const PhoneLink = ({ phone }: { phone: string }) => (
  <a href={`tel:${phone}`} className="inline-flex items-center gap-1.5 text-teal hover:text-teal-dark">
    <Phone size={14} aria-hidden />
    {phone}
  </a>
);
