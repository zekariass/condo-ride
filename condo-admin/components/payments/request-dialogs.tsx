"use client";

import { useRef, useState, type FormEvent, type ReactNode } from "react";

import { Modal } from "@/components/modal";
import { AmountField } from "@/components/pricing/parts";
import { describedBy, Field } from "@/components/routes/field";
import { cls } from "@/components/ui";
import { problemText } from "@/components/verification/action-dialog";
import { createReceiptAction, requestCorrectionAction, requestLimitsAction, requestOverrideAction, requestPaymentAction } from "@/lib/actions/payments";
import type { ActionError } from "@/lib/api";
import type { DriverPosition, EvidenceType, Liability, PaymentMethod } from "@/lib/api-types-m4";
import { formatAddisDateTime, formatAddisDayMonth } from "@/lib/format";
import { formatBirr, inputMinor, parseHundredths } from "@/lib/money";
import {
  addisDay,
  EVIDENCE_MAX,
  isDay,
  isReference,
  lastOverrideDay,
  LIMIT_MAX,
  LIMIT_MIN,
  normaliseReference,
  PAID_DAYS_BACK,
  parseRides,
  PAYMENT_MAX,
  PAYMENT_MIN,
  REASON_MAX,
  REASON_MIN,
  sniffType,
} from "@/lib/payments";
import { PAYMENT_METHOD_LABEL, t } from "@/lib/strings";

import { ErrorBanner, wideSecondary } from "./parts";
import { fieldError, useSubmission } from "./use-submission";

const f = t.payments.form;

type Errors = Record<string, string | undefined>;
type DialogProps = { onClose: () => void; onSent: () => void };

export const invalid = (errors: Errors): ActionError | null => {
  const found = Object.entries(errors).filter((e): e is [string, string] => !!e[1]);
  return found.length ? { ok: false, code: "VALIDATION_FAILED", message: found[0][1], fieldErrors: Object.fromEntries(found) } : null;
};

export const reasonError = (text: string, optional = false): string | undefined => {
  const length = text.trim().length;
  return (optional && !length) || (length >= REASON_MIN && length <= REASON_MAX) ? undefined : f.reasonLength;
};

const rangeError = (minor: number | null, min: number, max: number): string | undefined =>
  minor === null ? f.pay.amountInvalid : minor < min || minor > max ? f.pay.amountRange(formatBirr(min), formatBirr(max)) : undefined;

/** Frame of the A08 request dialogs. `fields` are the names that show their own error; anything else goes in the banner. */
export function RequestForm({
  id,
  title,
  body,
  fields,
  error,
  pending,
  status,
  onSubmit,
  onClose,
  children,
}: {
  id: string;
  title: string;
  body: string;
  fields: string[];
  error: ActionError | null;
  pending: boolean;
  status?: string | null;
  onSubmit: () => void;
  onClose: () => void;
  children: ReactNode;
}) {
  const shown = fields.some((name) => fieldError(error, name));
  const submit = (e: FormEvent) => {
    e.preventDefault();
    onSubmit();
  };
  return (
    <Modal open onClose={onClose} labelledBy={`${id}-title`}>
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <div className="flex flex-col gap-2">
          <h2 id={`${id}-title`} className="text-base font-bold">
            {title}
          </h2>
          <p className="text-[13px] text-muted">{body}</p>
        </div>
        {children}
        {error && !shown ? <ErrorBanner>{Object.values(error.fieldErrors ?? {})[0] ?? problemText(error)}</ErrorBanner> : null}
        <div className="flex flex-wrap items-center justify-end gap-2">
          <span role="status" className="mr-auto text-xs text-muted">
            {pending ? status : null}
          </span>
          <button type="button" onClick={onClose} className={wideSecondary}>
            {t.common.cancel}
          </button>
          <button type="submit" disabled={pending} className={cls.btnPrimary}>
            {pending ? f.asking : f.ask}
          </button>
        </div>
      </form>
    </Modal>
  );
}

export function TextArea({ id, label, value, onChange, error, placeholder }: { id: string; label: string; value: string; onChange: (v: string) => void; error?: string; placeholder?: string }) {
  return (
    <Field id={id} label={label} error={error}>
      <textarea
        id={id}
        rows={2}
        value={value}
        maxLength={REASON_MAX}
        placeholder={placeholder}
        onChange={(e) => onChange(e.target.value)}
        aria-invalid={!!error || undefined}
        aria-describedby={describedBy(id, error)}
        className={`${cls.input} h-auto py-2`}
      />
    </Field>
  );
}

function DayField({ id, label, value, min, max, onChange, error, hint }: { id: string; label: string; value: string; min: string; max: string; onChange: (v: string) => void; error?: string; hint?: string }) {
  return (
    <Field id={id} label={label} error={error} hint={hint}>
      <input id={id} type="date" value={value} min={min} max={max} onChange={(e) => onChange(e.target.value)} aria-invalid={!!error || undefined} aria-describedby={describedBy(id, error, hint)} className={cls.input} />
    </Field>
  );
}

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

/** 84:107 · Record a payment that arrived in the Condo Ride account. */
export function PaymentDialog({ position, onClose, onSent }: DialogProps & { position: DriverPosition }) {
  const { driver, outstanding } = position;
  const p = f.pay;
  const [today] = useState(() => addisDay(Date.now()));
  const [earliest] = useState(() => addisDay(Date.now(), -PAID_DAYS_BACK));
  const [method, setMethod] = useState<PaymentMethod>("BANK_TRANSFER");
  const [amount, setAmount] = useState("");
  const [reference, setReference] = useState("");
  const [paidOn, setPaidOn] = useState(today);
  const [receipt, setReceipt] = useState<{ file: File; type: EvidenceType } | null>(null);
  const [note, setNote] = useState("");
  const [uploading, setUploading] = useState(false);
  const uploaded = useRef<{ file: File; evidenceId: string } | null>(null);
  const picker = useRef<HTMLInputElement>(null);
  const { submit, pending, error, setError } = useSubmission();

  const minor = parseHundredths(amount);
  const over = minor !== null && minor <= PAYMENT_MAX ? minor - outstanding.amountMinor : 0;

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
    setReceipt(type ? { file, type } : null);
    setError(problem ? invalid({ evidenceId: problem }) : null);
  }

  function send() {
    const refused = invalid({
      amount: rangeError(minor, PAYMENT_MIN, PAYMENT_MAX),
      reference: !normaliseReference(reference) ? p.referenceMissing : isReference(normaliseReference(reference)) ? undefined : p.referenceInvalid,
      paidOn: isDay(paidOn) && paidOn <= today && paidOn >= earliest ? undefined : p.paidOnInvalid,
      evidenceId: receipt ? undefined : p.receiptMissing,
      reason: reasonError(note, true),
    });
    if (refused || !receipt || minor === null) return setError(refused);
    const { file, type } = receipt;
    const input = { amountMinor: minor, method, reference: normaliseReference(reference), paidOn, note: note.trim() };
    submit(
      { ...input, file: [file.name, file.size, file.lastModified] },
      async (key) => {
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
        const res = await requestPaymentAction(driver.id, { ...input, evidenceId: uploaded.current.evidenceId }, key);
        // INVALID_STATE can mean that the file never arrived or belongs to another request: the next attempt uploads it again.
        if (!res.ok && (res.code === "INVALID_STATE" || fieldError(res, "evidenceId"))) uploaded.current = null;
        return res;
      },
      onSent,
    );
  }

  const receiptError = fieldError(error, "evidenceId");
  return (
    <RequestForm
      id="pay"
      title={p.title}
      body={p.body(driver.name, formatBirr(outstanding.amountMinor))}
      fields={["amount", "reference", "paidOn", "evidenceId", "reason"]}
      error={error}
      pending={pending}
      status={uploading ? p.uploading : null}
      onSubmit={send}
      onClose={onClose}
    >
      <Field id="pay-method" label={p.method}>
        <select id="pay-method" value={method} onChange={(e) => setMethod(e.target.value as PaymentMethod)} className={`${cls.input} pr-8`}>
          {Object.entries(PAYMENT_METHOD_LABEL).map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
      </Field>
      <AmountField id="pay-amount" label={p.amount} value={amount} onChange={setAmount} error={fieldError(error, "amount")} hint={over > 0 ? p.over(formatBirr(over)) : undefined} />
      <Field id="pay-reference" label={p.reference} error={fieldError(error, "reference")} hint={p.referenceHint}>
        <input
          id="pay-reference"
          value={reference}
          maxLength={100}
          autoComplete="off"
          autoCapitalize="characters"
          spellCheck={false}
          onChange={(e) => setReference(e.target.value)}
          aria-invalid={!!fieldError(error, "reference") || undefined}
          aria-describedby={describedBy("pay-reference", fieldError(error, "reference"), p.referenceHint)}
          className={cls.input}
        />
      </Field>
      <DayField id="pay-day" label={p.paidOn} value={paidOn} min={earliest} max={today} onChange={setPaidOn} error={fieldError(error, "paidOn")} />
      <Field id="pay-receipt" label={p.receipt} error={receiptError} hint={p.receiptHint}>
        <div className={`${cls.input} flex items-center gap-2 ${receiptError ? "border-danger" : ""}`}>
          {receipt ? (
            <span className="min-w-0 truncate">
              {receipt.file.name} · {sizeText(receipt.file.size)}
            </span>
          ) : null}
          <button type="button" onClick={() => picker.current?.click()} disabled={pending} className="shrink-0 font-semibold text-teal hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
            {receipt ? p.change : p.choose}
          </button>
          <input
            ref={picker}
            id="pay-receipt"
            type="file"
            tabIndex={-1}
            accept="image/jpeg,image/png,application/pdf"
            aria-describedby={describedBy("pay-receipt", receiptError, p.receiptHint)}
            onChange={(e) => {
              void choose(e.target.files?.[0]);
              // Choosing the same file again must count as a change.
              e.target.value = "";
            }}
            className="sr-only"
          />
        </div>
      </Field>
      <TextArea id="pay-note" label={p.note} value={note} onChange={setNote} placeholder={p.notePlaceholder} error={fieldError(error, "reason")} />
    </RequestForm>
  );
}

/** 84:154 · The commission of one trip was wrong, or nobody expects it any more. */
export function CorrectionDialog({ trip, onClose, onSent }: DialogProps & { trip: Liability }) {
  const c = f.correct;
  const owed = formatBirr(trip.outstanding.amountMinor);
  const open = trip.outstanding.amountMinor > 0;
  const [kind, setKind] = useState<"reversal" | "write-off">("reversal");
  const [reason, setReason] = useState("");
  const { submit, pending, error, setError } = useSubmission();
  const send = () => {
    const refused = invalid({ reason: reasonError(reason) });
    if (refused) return setError(refused);
    submit({ kind, reason }, (key) => requestCorrectionAction(trip.id, kind, reason, key), onSent);
  };
  return (
    <RequestForm
      id="correct"
      title={c.title}
      body={c.body(`${trip.route.code} · ${trip.route.nameEn}`, formatAddisDateTime(trip.completedAt), owed, formatBirr(trip.amount.amountMinor))}
      fields={["reason"]}
      error={error}
      pending={pending}
      onSubmit={send}
      onClose={onClose}
    >
      <Field id="correct-kind" label={c.what} hint={c.hint(owed)}>
        <select id="correct-kind" value={kind} onChange={(e) => setKind(e.target.value as typeof kind)} aria-describedby="correct-kind-hint" className={`${cls.input} pr-8`}>
          <option value="reversal">{c.reversal}</option>
          {open ? <option value="write-off">{c.writeOff}</option> : null}
        </select>
      </Field>
      <TextArea id="correct-reason" label={f.reason} value={reason} onChange={setReason} error={fieldError(error, "reason")} />
    </RequestForm>
  );
}

/** 84:171 · Cash bookings until a day, whatever is owed. */
export function OverrideDialog({ position, onClose, onSent }: DialogProps & { position: DriverPosition }) {
  const a = f.allow;
  const [today] = useState(() => addisDay(Date.now()));
  const [latest] = useState(() => lastOverrideDay(Date.now()));
  const [day, setDay] = useState("");
  const [reason, setReason] = useState("");
  const { submit, pending, error, setError } = useSubmission();
  const send = () => {
    const refused = invalid({ until: isDay(day) && day >= today && day <= latest ? undefined : a.invalid, reason: reasonError(reason) });
    if (refused) return setError(refused);
    submit({ day, reason }, (key) => requestOverrideAction(position.driver.id, day, reason, key), onSent);
  };
  return (
    <RequestForm id="allow" title={a.title} body={a.body(position.driver.name)} fields={["until", "reason"]} error={error} pending={pending} onSubmit={send} onClose={onClose}>
      <DayField id="allow-day" label={a.until} value={day} min={today} max={latest} onChange={setDay} error={fieldError(error, "until")} hint={a.hint} />
      <TextArea id="allow-reason" label={f.reason} value={reason} onChange={setReason} error={fieldError(error, "reason")} />
    </RequestForm>
  );
}

/** The driver may take cash whatever is owed, and that should stop before its last day. */
export function EndOverrideDialog({ position, onClose, onSent }: DialogProps & { position: DriverPosition }) {
  const e = f.endOverride;
  const [reason, setReason] = useState("");
  const { submit, pending, error, setError } = useSubmission();
  const send = () => {
    const refused = invalid({ reason: reasonError(reason) });
    if (refused) return setError(refused);
    submit({ end: true, reason }, (key) => requestOverrideAction(position.driver.id, null, reason, key), onSent);
  };
  return (
    <RequestForm
      id="end-override"
      title={e.title}
      body={e.body(position.driver.name, position.overrideUntil ? formatAddisDayMonth(position.overrideUntil) : "")}
      fields={["reason"]}
      error={error}
      pending={pending}
      onSubmit={send}
      onClose={onClose}
    >
      <TextArea id="end-override-reason" label={f.reason} value={reason} onChange={setReason} error={fieldError(error, "reason")} />
    </RequestForm>
  );
}

/** 84:191 · The general limits, or the ones of one driver. */
export function LimitsDialog({ driver, current, onClose, onSent }: DialogProps & { driver?: { id: string; name: string; ownLimits: boolean }; current: { maxRides: number; maxAmountMinor: number } }) {
  const l = f.limits;
  const [useGeneral, setUseGeneral] = useState(false);
  const [rides, setRides] = useState(String(current.maxRides));
  const [amount, setAmount] = useState(inputMinor(current.maxAmountMinor));
  const [reason, setReason] = useState("");
  const { submit, pending, error, setError } = useSubmission();
  const send = () => {
    const maxRides = parseRides(rides);
    const maxAmountMinor = parseHundredths(amount);
    const refused = invalid({
      maxRides: useGeneral || maxRides !== null ? undefined : l.ridesInvalid,
      maxAmount: useGeneral ? undefined : rangeError(maxAmountMinor, LIMIT_MIN, LIMIT_MAX),
      reason: reasonError(reason),
    });
    if (refused) return setError(refused);
    const limits = useGeneral || maxRides === null || maxAmountMinor === null ? null : { maxRides, maxAmountMinor };
    submit({ limits, reason }, (key) => requestLimitsAction(driver?.id ?? null, limits, reason, key), onSent);
  };
  const ridesError = fieldError(error, "maxRides");
  return (
    <RequestForm
      id="limits"
      title={driver ? l.driverTitle(driver.name) : l.title}
      body={driver ? l.driverBody : l.body}
      fields={useGeneral ? ["reason"] : ["maxRides", "maxAmount", "reason"]}
      error={error}
      pending={pending}
      onSubmit={send}
      onClose={onClose}
    >
      {driver?.ownLimits ? (
        <fieldset className="flex flex-col gap-1.5">
          <legend className={`${cls.label} mb-1.5`}>{l.which}</legend>
          <div className="flex flex-wrap gap-x-4 gap-y-2 text-[13px]">
            {[false, true].map((general) => (
              <label key={String(general)} className="inline-flex items-center gap-1.5 font-medium">
                <input type="radio" name="limits-which" checked={useGeneral === general} onChange={() => setUseGeneral(general)} className="size-4 accent-teal" />
                {general ? l.general : l.own}
              </label>
            ))}
          </div>
        </fieldset>
      ) : null}
      {useGeneral ? null : (
        <>
          <Field id="limits-rides" label={l.rides} error={ridesError}>
            <input
              id="limits-rides"
              inputMode="numeric"
              autoComplete="off"
              value={rides}
              onChange={(e) => setRides(e.target.value)}
              aria-invalid={!!ridesError || undefined}
              aria-describedby={describedBy("limits-rides", ridesError)}
              className={`${cls.input} tabular-nums`}
            />
          </Field>
          <AmountField id="limits-amount" label={l.amount} value={amount} onChange={setAmount} error={fieldError(error, "maxAmount")} />
        </>
      )}
      <TextArea id="limits-reason" label={f.reason} value={reason} onChange={setReason} error={fieldError(error, "reason")} />
    </RequestForm>
  );
}
