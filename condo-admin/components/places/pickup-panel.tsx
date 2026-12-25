"use client";

import { AlertCircle, Check, ShieldCheck } from "lucide-react";
import { useOptimistic, useRef, useState, useTransition } from "react";

import { Banner, Card, cls } from "@/components/ui";
import { checkComplianceAction, updatePlaceAction } from "@/lib/actions/places";
import type { ActionError } from "@/lib/api";
import type { Place } from "@/lib/api-types";
import { formatAddisDateTime } from "@/lib/format";
import { t } from "@/lib/strings";

import { pickupState } from "./place-badges";

const problemText = (err: ActionError) => Object.values(err.fieldErrors ?? {})[0] ?? err.detail ?? err.message;

/**
 * A04a pickup & compliance (Figma 50:64 right column; states 51:64 confirm, 51:89 checked, 51:109 in use).
 * Order enforced by the API: created without pickup → compliance check (audited statement) → allow pickup.
 * Toggles save at once; a 409 INVALID_STATE (an active route version needs the pickup) shows the API's detail.
 */
export function PickupPanel({ place }: { place: Place }) {
  const p = t.places.pickup;
  const c = t.places.confirm;
  const state = pickupState(place);
  const checked = !!place.complianceCheckedAt;
  const dialog = useRef<HTMLDialogElement>(null);
  const [note, setNote] = useState("");
  const [confirmed, setConfirmed] = useState(false);
  const [dialogError, setDialogError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [recording, startRecord] = useTransition();
  const [toggling, startToggle] = useTransition();
  // The switch moves at once; it falls back to the stored value if the API says no.
  const [flags, setFlags] = useOptimistic({ pickupAllowed: place.pickupAllowed, dropoffAllowed: place.dropoffAllowed });

  function open() {
    setNote("");
    setConfirmed(false);
    setDialogError(null);
    dialog.current?.showModal();
  }

  function record(e: React.FormEvent) {
    e.preventDefault();
    if (!confirmed) return;
    startRecord(async () => {
      const res = await checkComplianceAction(place.id, note, confirmed);
      if (res.ok) {
        dialog.current?.close();
        setError(null);
      } else setDialogError(problemText(res));
    });
  }

  function toggle(field: "pickupAllowed" | "dropoffAllowed", value: boolean) {
    setError(null);
    startToggle(async () => {
      setFlags((prev) => ({ ...prev, [field]: value }));
      const res = await updatePlaceAction(place.id, { [field]: value });
      if (!res.ok) setError(problemText(res));
    });
  }

  const badge =
    state === "pickup"
      ? { text: p.allowed, style: "bg-success-light text-success" }
      : !checked
        ? { text: p.checkNeeded, style: "bg-amber-light text-amber-dark" }
        : { text: p.off, style: "bg-canvas text-muted" };

  return (
    <Card className="flex flex-col gap-3 p-5">
      <div className="flex items-center gap-2">
        <h3 className="flex-1 text-base font-bold">{p.title}</h3>
        <span className={`rounded-md px-1.5 py-1 text-[11px] leading-none font-semibold ${badge.style}`}>{badge.text}</span>
      </div>

      {checked ? (
        <Banner tone="success">
          <ShieldCheck size={18} className="mt-px shrink-0" aria-hidden />
          <span>{p.checkedAt(formatAddisDateTime(place.complianceCheckedAt!))}</span>
        </Banner>
      ) : (
        <>
          <Banner tone="warning">
            <ShieldCheck size={18} className="mt-px shrink-0" aria-hidden />
            <span className="font-normal text-ink">{p.why}</span>
          </Banner>
          <ol className="flex flex-col gap-2.5">
            <Step n={1} title={p.step1} state="done" />
            <Step n={2} title={p.step2} sub={p.step2Sub} state="now" />
            <Step n={3} title={p.step3} sub={p.step3Sub} state="later" />
          </ol>
          <button type="button" onClick={open} className={cls.btnPrimary}>
            {p.record}
          </button>
        </>
      )}

      <Toggle label={p.allowPickup} checked={flags.pickupAllowed} disabled={!checked || toggling} onChange={(v) => toggle("pickupAllowed", v)} />
      <Toggle label={p.allowDropoff} checked={flags.dropoffAllowed} disabled={toggling} onChange={(v) => toggle("dropoffAllowed", v)} />
      {error ? (
        <Banner tone="danger">
          <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
          <span>{error}</span>
        </Banner>
      ) : (
        <p className="text-[11px] text-muted">{p.savedNow}</p>
      )}

      <dialog
        ref={dialog}
        aria-labelledby="compliance-title"
        className="m-auto w-[min(30rem,calc(100vw-2rem))] rounded-card bg-white p-6 text-ink shadow-card backdrop:bg-sidebar/55"
      >
        <form onSubmit={record} className="flex flex-col gap-3.5">
          <div className="flex items-center gap-2.5">
            <span className="flex size-9 items-center justify-center rounded-control bg-teal-bg text-teal">
              <ShieldCheck size={20} aria-hidden />
            </span>
            <h2 id="compliance-title" className="text-base font-bold">
              {c.title(place.nameEn)}
            </h2>
          </div>
          <p className="text-[13px] text-ink">{c.body}</p>
          <div className="flex flex-col gap-1.5">
            <label htmlFor="compliance-note" className={cls.label}>
              {c.note}
            </label>
            <textarea
              id="compliance-note"
              value={note}
              onChange={(e) => setNote(e.target.value)}
              rows={3}
              maxLength={500}
              placeholder={c.notePlaceholder}
              className={`${cls.input} h-auto py-2`}
            />
            <p className="text-[11px] text-muted">{c.noteHint}</p>
          </div>
          <label className="flex items-start gap-2.5 text-[13px] font-medium">
            <input type="checkbox" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} className="mt-0.5 size-4 shrink-0 accent-teal" />
            {c.statement}
          </label>
          {dialogError ? (
            <Banner tone="danger">
              <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
              <span>{dialogError}</span>
            </Banner>
          ) : null}
          <div className="flex justify-end gap-2">
            <button type="button" onClick={() => dialog.current?.close()} className={`${cls.btnSecondary} h-10 text-[13px]`}>
              {t.common.cancel}
            </button>
            <button type="submit" disabled={!confirmed || recording} className={cls.btnPrimary}>
              {recording ? c.submitting : c.submit}
            </button>
          </div>
        </form>
      </dialog>
    </Card>
  );
}

function Step({ n, title, sub, state }: { n: number; title: string; sub?: string; state: "done" | "now" | "later" }) {
  const dot = { done: "bg-success text-white", now: "bg-teal text-white", later: "bg-canvas text-muted" }[state];
  return (
    <li className="flex gap-2.5" aria-current={state === "now" ? "step" : undefined}>
      <span className={`flex size-5.5 shrink-0 items-center justify-center rounded-full text-[11px] font-bold ${dot}`}>
        {state === "done" ? <Check size={12} strokeWidth={3} aria-hidden /> : n}
      </span>
      <span className="flex flex-col">
        <span className={`text-[13px] font-semibold ${state === "later" ? "text-muted" : "text-ink"}`}>{title}</span>
        {sub ? <span className="text-[11px] text-muted">{sub}</span> : null}
      </span>
    </li>
  );
}

function Toggle({ label, checked, disabled, onChange }: { label: string; checked: boolean; disabled?: boolean; onChange: (v: boolean) => void }) {
  return (
    <label className={`flex items-center gap-2.5 ${disabled ? "opacity-50" : "cursor-pointer"}`}>
      <span className="flex-1 text-[13px] font-semibold">{label}</span>
      <input type="checkbox" role="switch" checked={checked} disabled={disabled} onChange={(e) => onChange(e.target.checked)} className="peer sr-only" />
      <span
        aria-hidden
        className="relative h-5 w-9 shrink-0 rounded-full bg-line transition-colors peer-checked:bg-teal peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-teal after:absolute after:top-0.5 after:left-0.5 after:size-4 after:rounded-full after:bg-white after:transition-transform peer-checked:after:translate-x-4"
      />
    </label>
  );
}
