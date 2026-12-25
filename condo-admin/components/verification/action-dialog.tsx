"use client";

import { AlertCircle } from "lucide-react";
import { useState, useTransition, type ReactNode } from "react";

import { Modal } from "@/components/modal";
import { describedBy } from "@/components/routes/field";
import { Banner, cls } from "@/components/ui";
import type { ActionError } from "@/lib/api";
import { t } from "@/lib/strings";

export type DialogResult = { ok: true } | ActionError;

type TextField = { field: string; label: string; hint?: string; placeholder?: string; maxLength?: number };
type NumberField = { field: string; label: string; hint?: string; min: number; max: number; initial?: number };

/**
 * What a failed action shows: the API's own explanation when it has one (409 detail; the page has reloaded behind
 * the dialog by then), else the friendly message.
 */
export function problemText(err: ActionError): string {
  return err.detail ?? err.message;
}

/**
 * Confirmation for one decision (A02b request changes, A02c reject, A02f suspend, …), with a required text field
 * or a number where the contract asks for one. The dialog closes on success; problems stay in it.
 */
export function ActionDialog({
  open,
  onClose,
  id,
  title,
  body,
  icon,
  tone = "primary",
  confirmLabel,
  text,
  number,
  onConfirm,
}: {
  open: boolean;
  onClose: () => void;
  id: string;
  title: string;
  body?: ReactNode;
  icon?: ReactNode;
  tone?: "primary" | "danger";
  confirmLabel: string;
  text?: TextField;
  number?: NumberField;
  onConfirm: (values: { text: string; number: number }) => Promise<DialogResult>;
}) {
  return (
    <Modal open={open} onClose={onClose} labelledBy={`${id}-title`}>
      <DialogBody {...{ onClose, id, title, body, icon, tone, confirmLabel, text, number, onConfirm }} />
    </Modal>
  );
}

function DialogBody({
  onClose,
  id,
  title,
  body,
  icon,
  tone,
  confirmLabel,
  text,
  number,
  onConfirm,
}: Omit<Parameters<typeof ActionDialog>[0], "open">) {
  const [value, setValue] = useState("");
  const [num, setNum] = useState(number?.initial != null ? String(number.initial) : "");
  const [error, setError] = useState<ActionError | null>(null);
  const [pending, start] = useTransition();
  const textError = text ? error?.fieldErrors?.[text.field] : undefined;
  const numberError = number ? error?.fieldErrors?.[number.field] : undefined;
  const bannerError = error && !textError && !numberError ? problemText(error) : null;

  function submit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    start(async () => {
      const res = await onConfirm({ text: value, number: Number(num) });
      if (res.ok) onClose();
      else setError(res);
    });
  }

  const textId = `${id}-text`;
  const numberId = `${id}-number`;
  return (
    <form onSubmit={submit} className="flex flex-col gap-4" noValidate>
      <div className="flex items-center gap-3">
        {icon ? (
          <span className={`flex size-9 shrink-0 items-center justify-center rounded-control ${tone === "danger" ? "bg-danger-light text-danger" : "bg-teal-bg text-teal"}`}>
            {icon}
          </span>
        ) : null}
        <h2 id={`${id}-title`} className="text-base font-bold">
          {title}
        </h2>
      </div>
      {body ? <div className="text-[13px] text-ink">{body}</div> : null}
      {number ? (
        <div className="flex flex-col gap-1.5">
          <label htmlFor={numberId} className={cls.label}>
            {number.label}
          </label>
          <input
            id={numberId}
            type="number"
            inputMode="numeric"
            min={number.min}
            max={number.max}
            value={num}
            onChange={(e) => setNum(e.target.value)}
            aria-invalid={!!numberError || undefined}
            aria-describedby={describedBy(numberId, numberError, number.hint)}
            className={cls.input.replace("w-full", "w-32")}
            autoFocus
          />
          {numberError ? (
            <p id={`${numberId}-error`} className="text-xs font-medium text-danger">
              {numberError}
            </p>
          ) : number.hint ? (
            <p id={`${numberId}-hint`} className="text-xs text-muted">
              {number.hint}
            </p>
          ) : null}
        </div>
      ) : null}
      {text ? (
        <div className="flex flex-col gap-1.5">
          <label htmlFor={textId} className={cls.label}>
            {text.label}
          </label>
          <textarea
            id={textId}
            value={value}
            onChange={(e) => setValue(e.target.value)}
            rows={4}
            maxLength={text.maxLength ?? 1000}
            placeholder={text.placeholder}
            aria-invalid={!!textError || undefined}
            aria-describedby={describedBy(textId, textError, text.hint)}
            className={`${cls.input} h-auto py-2`}
            autoFocus={!number}
          />
          {textError ? (
            <p id={`${textId}-error`} className="text-xs font-medium text-danger">
              {textError}
            </p>
          ) : text.hint ? (
            <p id={`${textId}-hint`} className="text-xs text-muted">
              {text.hint}
            </p>
          ) : null}
        </div>
      ) : null}
      {bannerError ? (
        <Banner tone="danger">
          <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
          <span>{bannerError}</span>
        </Banner>
      ) : null}
      <div className="flex justify-end gap-2">
        <button type="button" onClick={onClose} className={`${cls.btnSecondary} h-10 text-[13px]`}>
          {t.common.cancel}
        </button>
        <button
          type="submit"
          disabled={pending}
          className={tone === "danger" ? `${cls.btnPrimary} bg-danger hover:bg-danger/90 focus-visible:outline-danger` : cls.btnPrimary}
        >
          {pending ? t.common.saving : confirmLabel}
        </button>
      </div>
    </form>
  );
}
