"use client";

import { useRef, useState } from "react";

import { describedBy, Field } from "@/components/routes/field";
import { cls } from "@/components/ui";
import { createReceiptAction } from "@/lib/actions/payments";
import type { ActionError } from "@/lib/api";
import type { EvidenceType, PaymentMethod } from "@/lib/api-types-m4";
import { EVIDENCE_MAX, isReference, normaliseReference, sniffType } from "@/lib/payments";
import { PAYMENT_METHOD_LABEL, t } from "@/lib/strings";

import { fieldError } from "./use-submission";

/** What the dialogs ask about a transfer, whichever way it went: how, its number, and the receipt. */

const p = t.payments.form.pay;

type Result = { ok: true } | ActionError;

export const referenceError = (typed: string): string | undefined => {
  const reference = normaliseReference(typed);
  return !reference ? p.referenceMissing : isReference(reference) ? undefined : p.referenceInvalid;
};

const sizeText = (bytes: number) => (bytes < 1024 * 1024 ? `${Math.max(1, Math.round(bytes / 1024))} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`);

/** Straight from the browser to storage: the receipt never passes through this app. @return whether it arrived */
async function upload(file: File, to: { url: string; headers: Record<string, string> }): Promise<boolean> {
  // Browsers set these two themselves and refuse them from a page.
  const headers = Object.entries(to.headers).filter(([name]) => !/^(host|content-length)$/i.test(name));
  try {
    return (await fetch(to.url, { method: "PUT", headers, body: file, referrerPolicy: "no-referrer", signal: AbortSignal.timeout(120_000) })).ok;
  } catch {
    return false;
  }
}

/** A chosen receipt, checked before it is uploaded. `onProblem` gets what is wrong with a file, or nothing for a good one. */
export function useReceipt(onProblem: (problem?: string) => void) {
  const [chosen, setChosen] = useState<{ file: File; type: EvidenceType } | null>(null);
  const [uploading, setUploading] = useState(false);
  const uploaded = useRef<{ file: File; evidenceId: string } | null>(null);

  async function choose(file: File | undefined) {
    if (!file) return;
    let problem: string | undefined;
    let type: EvidenceType | null = null;
    if (!file.size) problem = p.receiptEmpty;
    else if (file.size > EVIDENCE_MAX) problem = p.receiptSize;
    else {
      type = await file.slice(0, 8).arrayBuffer().then((head) => sniffType(new Uint8Array(head)), () => null);
      if (!type) problem = p.receiptType;
    }
    setChosen(type ? { file, type } : null);
    onProblem(problem);
  }

  /** Uploads the file unless that was done, then sends the request about it. Both with the key of this attempt. */
  async function send(key: string, request: (evidenceId: string) => Promise<Result>): Promise<Result> {
    if (!chosen) return { ok: false, code: "VALIDATION_FAILED", message: p.receiptMissing, fieldErrors: { evidenceId: p.receiptMissing } };
    const { file, type } = chosen;
    if (uploaded.current?.file !== file) {
      setUploading(true);
      try {
        const ticket = await createReceiptAction(type, file.size, key);
        if (!ticket.ok) return ticket;
        // A definite failure, so that the next attempt starts with a new key and a new place to upload to.
        if (!(await upload(file, ticket.data.upload))) return { ok: false, code: "UPLOAD_FAILED", message: p.uploadFailed };
        uploaded.current = { file, evidenceId: ticket.data.evidenceId };
      } finally {
        setUploading(false);
      }
    }
    const res = await request(uploaded.current.evidenceId);
    // INVALID_STATE can mean that the file never arrived or belongs to another request: the next attempt uploads it again.
    if (!res.ok && (res.code === "INVALID_STATE" || fieldError(res, "evidenceId"))) uploaded.current = null;
    return res;
  }

  /** The same for the same file, to tell one attempt from another. */
  const fingerprint = chosen ? [chosen.file.name, chosen.file.size, chosen.file.lastModified] : null;
  return { chosen, choose, send, uploading, fingerprint };
}

export function MethodField({ id, label, value, onChange }: { id: string; label: string; value: PaymentMethod; onChange: (v: PaymentMethod) => void }) {
  return (
    <Field id={id} label={label}>
      <select id={id} value={value} onChange={(e) => onChange(e.target.value as PaymentMethod)} className={`${cls.input} pr-8`}>
        {Object.entries(PAYMENT_METHOD_LABEL).map(([value, label]) => (
          <option key={value} value={value}>
            {label}
          </option>
        ))}
      </select>
    </Field>
  );
}

export function ReferenceField({ id, value, onChange, error }: { id: string; value: string; onChange: (v: string) => void; error?: string }) {
  return (
    <Field id={id} label={p.reference} error={error} hint={p.referenceHint}>
      <input
        id={id}
        value={value}
        maxLength={100}
        autoComplete="off"
        autoCapitalize="characters"
        spellCheck={false}
        onChange={(e) => onChange(e.target.value)}
        aria-invalid={!!error || undefined}
        aria-describedby={describedBy(id, error, p.referenceHint)}
        className={cls.input}
      />
    </Field>
  );
}

export function ReceiptField({ id, receipt, disabled, error }: { id: string; receipt: ReturnType<typeof useReceipt>; disabled: boolean; error?: string }) {
  const picker = useRef<HTMLInputElement>(null);
  const { chosen } = receipt;
  return (
    <Field id={id} label={p.receipt} error={error} hint={p.receiptHint}>
      <div className={`${cls.input} flex items-center gap-2 ${error ? "border-danger" : ""}`}>
        {chosen ? (
          <span className="min-w-0 truncate">
            {chosen.file.name} · {sizeText(chosen.file.size)}
          </span>
        ) : null}
        <button type="button" onClick={() => picker.current?.click()} disabled={disabled} className="shrink-0 font-semibold text-teal hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
          {chosen ? p.change : p.choose}
        </button>
        <input
          ref={picker}
          id={id}
          type="file"
          tabIndex={-1}
          accept="image/jpeg,image/png,application/pdf"
          aria-describedby={describedBy(id, error, p.receiptHint)}
          onChange={(e) => {
            void receipt.choose(e.target.files?.[0]);
            // Choosing the same file again must count as a change.
            e.target.value = "";
          }}
          className="sr-only"
        />
      </div>
    </Field>
  );
}
