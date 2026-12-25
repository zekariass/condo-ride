"use client";

import { AlertCircle, CheckCircle2 } from "lucide-react";
import { useRouter } from "next/navigation";
import { useEffect, useState, type ReactNode } from "react";

import { describedBy, Field } from "@/components/routes/field";
import { Banner, cls } from "@/components/ui";
import { ActionDialog } from "@/components/verification/action-dialog";
import { Pill } from "@/components/verification/badges";
import type { RuleBase } from "@/lib/api-types-m3a";
import { addisLocalToIso, isoToAddisLocal } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { MAX_LEAD_MS, phaseOf, startsOnApproval, type Phase } from "@/lib/pricing";
import { t } from "@/lib/strings";

const p = t.pricing;

const TONE = { LIVE: "success", SCHEDULED: "info", PENDING: "warning", DRAFT: "muted", ENDED: "muted" } as const satisfies Record<Phase, string>;

/** Live, approved but not started, waiting, draft (or returned), ended. */
export function PhaseBadge({ rule, now }: { rule: RuleBase; now: number }) {
  const phase = phaseOf(rule, now);
  if (phase === "DRAFT" && rule.returnReason) return <Pill tone="danger">{p.returned}</Pill>;
  return <Pill tone={TONE[phase]}>{p.phase[phase]}</Pill>;
}

export type Notice = { tone: "success" | "danger"; text: string };

export function NoticeBanner({ notice }: { notice: Notice | null }) {
  if (!notice) return null;
  const Icon = notice.tone === "success" ? CheckCircle2 : AlertCircle;
  return (
    <Banner tone={notice.tone}>
      <Icon size={18} className="mt-px shrink-0" aria-hidden />
      <span>{notice.text}</span>
    </Banner>
  );
}

export function TitledBanner({ tone, title, children }: { tone: "danger" | "warning" | "info"; title: string; children: ReactNode }) {
  return (
    <Banner tone={tone}>
      <span className="flex flex-col gap-0.5">
        <span className="font-semibold">{title}</span>
        <span className="font-normal text-ink">{children}</span>
      </span>
    </Banner>
  );
}

/** "+5 ETB" with its percentage; increases and decreases differ by sign, not only by colour. */
export function Difference({ from, to, format = formatBirr, percent }: { from: number; to: number; format?: (n: number) => string; percent?: string | null }) {
  if (from === to) return <span className="text-muted">0</span>;
  return (
    <span className="font-semibold text-amber-dark tabular-nums">
      {to > from ? "+" : ""}
      {format(to - from)}
      {percent ? ` (${percent})` : ""}
    </span>
  );
}

export function AmountField({
  id,
  label,
  value,
  onChange,
  error,
  hint,
  autoFocus,
}: {
  id: string;
  label: string;
  value: string;
  onChange: (v: string) => void;
  error?: string;
  hint?: string;
  autoFocus?: boolean;
}) {
  return (
    <Field id={id} label={label} error={error} hint={hint} className="min-w-0">
      <input
        id={id}
        inputMode="decimal"
        autoComplete="off"
        value={value}
        autoFocus={autoFocus}
        onChange={(e) => onChange(e.target.value)}
        aria-invalid={!!error || undefined}
        aria-describedby={describedBy(id, error, hint)}
        className={`${cls.input} tabular-nums`}
      />
    </Field>
  );
}

// ---------- When a change starts, and its note ----------

export type Start = { onDate: boolean; local: string };

export const startFrom = (rule: RuleBase | undefined, now: number): Start =>
  rule && !startsOnApproval(rule, now) ? { onDate: true, local: isoToAddisLocal(rule.effectiveFrom) } : { onDate: false, local: "" };

/** The instant to send, undefined for "when approved", or null when the typed date is missing, past or too far ahead. */
export function startIso(start: Start): string | undefined | null {
  if (!start.onDate) return undefined;
  const iso = addisLocalToIso(start.local);
  const lead = iso ? Date.parse(iso) - Date.now() : 0;
  return lead > 0 && lead < MAX_LEAD_MS ? iso : null;
}

export function StartField({ id, value, onChange, error }: { id: string; value: Start; onChange: (s: Start) => void; error?: string }) {
  return (
    <fieldset className="flex min-w-0 flex-col gap-1.5">
      <legend className={`${cls.label} mb-1.5`}>{p.form.appliesFrom}</legend>
      <div className="flex min-h-10 flex-wrap items-center gap-x-4 gap-y-2 text-[13px]">
        {[false, true].map((onDate) => (
          <label key={String(onDate)} className="inline-flex items-center gap-1.5 font-medium">
            <input type="radio" name={`${id}-mode`} checked={value.onDate === onDate} onChange={() => onChange({ ...value, onDate })} className="size-4 accent-teal" />
            {onDate ? p.form.onDate : p.form.onApproval}
          </label>
        ))}
      </div>
      {value.onDate ? (
        <>
          <label htmlFor={id} className="sr-only">
            {p.form.startLabel}
          </label>
          <input
            id={id}
            type="datetime-local"
            value={value.local}
            onChange={(e) => onChange({ ...value, local: e.target.value })}
            aria-invalid={!!error || undefined}
            aria-describedby={`${id}-hint`}
            className={cls.input}
          />
          <p id={`${id}-hint`} className={`text-xs ${error ? "font-medium text-danger" : "text-muted"}`}>
            {error ?? p.form.startLabel}
          </p>
        </>
      ) : null}
    </fieldset>
  );
}

export function NoteField({ id, value, onChange, error }: { id: string; value: string; onChange: (v: string) => void; error?: string }) {
  return (
    <Field id={id} label={p.form.note} error={error} className="min-w-0">
      <input id={id} value={value} maxLength={500} placeholder={p.form.notePlaceholder} onChange={(e) => onChange(e.target.value)} className={cls.input} />
    </Field>
  );
}

// ---------- Unsaved changes ----------

/**
 * While `dirty`, asks before a link of this app or a reload throws the typed prices away. Links are caught in the
 * capture phase, so the sidebar, the route list and the tabs are covered without knowing about this form.
 */
export function UnsavedGuard({ dirty }: { dirty: boolean }) {
  const router = useRouter();
  const [target, setTarget] = useState<string | null>(null);

  useEffect(() => {
    if (!dirty) return;
    const onUnload = (e: BeforeUnloadEvent) => e.preventDefault();
    const onClick = (e: MouseEvent) => {
      if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
      const a = (e.target as Element | null)?.closest?.("a[href]") as HTMLAnchorElement | null;
      if (!a || (a.target && a.target !== "_self") || a.origin !== location.origin) return;
      e.preventDefault();
      e.stopPropagation();
      setTarget(a.pathname + a.search + a.hash);
    };
    window.addEventListener("beforeunload", onUnload);
    document.addEventListener("click", onClick, true);
    return () => {
      window.removeEventListener("beforeunload", onUnload);
      document.removeEventListener("click", onClick, true);
    };
  }, [dirty]);

  return (
    <ActionDialog
      open={target !== null}
      onClose={() => setTarget(null)}
      id="unsaved"
      title={p.form.leaveTitle}
      body={p.form.leaveBody}
      confirmLabel={p.form.leave}
      onConfirm={async () => {
        if (target) router.push(target);
        return { ok: true };
      }}
    />
  );
}
