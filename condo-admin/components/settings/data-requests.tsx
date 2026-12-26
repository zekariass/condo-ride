"use client";

import { useCallback, useState, type FormEvent } from "react";

import { Modal } from "@/components/modal";
import { cell, ErrorBanner, SectionTitle, Table, TwoLines, wideSecondary } from "@/components/payments/parts";
import { fieldError, useSubmission } from "@/components/payments/use-submission";
import { NoticeBanner, type Notice } from "@/components/pricing/parts";
import { describedBy, Field } from "@/components/routes/field";
import { Card, cls, EmptyState, ErrorState } from "@/components/ui";
import { problemText } from "@/components/verification/action-dialog";
import { Pill } from "@/components/verification/badges";
import { LoadMore, StatusTabs, usePaged } from "@/components/verification/list-parts";
import { addDataRequestAction, answerDataRequestAction, dataRequestsAction } from "@/lib/actions/settings";
import { DATA_REQUEST_KINDS, type DataRequest, type DataRequestAnswer, type DataRequestPage, type NewDataRequest } from "@/lib/api-types-m7f";
import { formatAddisDate, formatDay } from "@/lib/format";
import { addisDay } from "@/lib/payments";
import { daysUntil, hasLongNumber } from "@/lib/settings";
import { t } from "@/lib/strings";

const d = t.dataProtection;
const q = d.requests;

const TONE = { OPEN: "warning", DONE: "success", REFUSED: "muted" } as const;
/** From here on the day stands out. */
const SOON_DAYS = 7;

/** A14b · What people asked about their data (Figma 113:693). */
export function DataRequests({ open, first, error, now }: { open: boolean; first: DataRequestPage | null; error: string | null; now: number }) {
  const more = useCallback((cursor: string) => dataRequestsAction(open, cursor), [open]);
  const { items, hasMore, loadMore, loading, error: moreError } = usePaged<DataRequest>(first, more);
  const [dialog, setDialog] = useState<"add" | DataRequest | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const today = addisDay(now);

  const show = (next: typeof dialog) => {
    setNotice(null);
    setDialog(next);
  };
  const done = (text: string) => () => {
    setNotice({ tone: "success", text });
    setDialog(null);
  };
  return (
    <section className="flex flex-col gap-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <SectionTitle title={q.title} body={q.body} />
        <button type="button" onClick={() => show("add")} className={cls.btnPrimary}>
          {q.add}
        </button>
      </div>
      <NoticeBanner notice={notice} />
      <StatusTabs
        label={q.title}
        tabs={[
          { value: "open", label: q.tabs.open },
          { value: "answered", label: q.tabs.closed },
        ]}
        current={open ? "open" : "answered"}
        href={(value) => (value === "open" ? "/settings/data-protection" : "/settings/data-protection?show=answered")}
      />
      <Card className="overflow-hidden">
        {error ? (
          <ErrorState message={error} />
        ) : !items.length ? (
          <EmptyState message={open ? q.emptyOpen : q.emptyClosed} />
        ) : (
          <>
            <Table head={open ? Object.values(q.col) : [q.col.kind, q.col.summary, q.col.received, q.closedCol, q.col.state]} hiddenLast={open} flush>
              {items.map((r) => {
                const left = daysUntil(r.dueOn, today);
                return (
                  <tr key={r.id} className="border-t border-line align-top">
                    <th scope="row" className={`${cell} font-normal whitespace-nowrap`}>
                      <TwoLines top={q.kind[r.kind]} sub={r.caseCode ? q.caseCode(r.caseCode) : null} />
                    </th>
                    <td className={`${cell} min-w-60 break-words`}>
                      <TwoLines top={r.summary} sub={r.outcome ?? q.writtenBy(r.createdBy.name)} />
                    </td>
                    <td className={`${cell} whitespace-nowrap`}>{formatDay(r.receivedOn)}</td>
                    <td className={`${cell} whitespace-nowrap`}>
                      {r.closedAt ? (
                        <TwoLines top={formatAddisDate(r.closedAt)} sub={r.closedBy ? q.answeredBy(r.closedBy.name) : null} />
                      ) : (
                        <TwoLines top={<span className={left < 0 ? "text-danger" : left <= SOON_DAYS ? "text-amber-dark" : ""}>{formatDay(r.dueOn)}</span>} sub={d.daysLeft(left)} />
                      )}
                    </td>
                    <td className={cell}>
                      <Pill tone={TONE[r.status]}>{q.status[r.status]}</Pill>
                    </td>
                    {open ? (
                      <td className={`${cell} text-right`}>
                        <button type="button" onClick={() => show(r)} aria-label={q.answerLabel(q.kind[r.kind], r.summary)} className={cls.btnSecondary}>
                          {q.answer}
                        </button>
                      </td>
                    ) : null}
                  </tr>
                );
              })}
            </Table>
            <LoadMore shown={d.showing(items.length)} label={d.more} hasMore={hasMore} loading={loading} error={moreError} onMore={loadMore} />
          </>
        )}
      </Card>
      {dialog === "add" ? <AddDialog today={today} onClose={() => setDialog(null)} onSaved={done(q.form.saved)} /> : null}
      {dialog && dialog !== "add" ? <AnswerDialog request={dialog} onClose={() => setDialog(null)} onSaved={done(q.close.saved)} /> : null}
    </section>
  );
}

type DialogProps = { onClose: () => void; onSaved: () => void };

const words = (text: string): string | undefined => (!text.trim() ? d.needed : hasLongNumber(text) ? d.hasNumber : undefined);

function AddDialog({ today, onClose, onSaved }: DialogProps & { today: string }) {
  const f = q.form;
  const [form, setForm] = useState<NewDataRequest>({ kind: "COPY", receivedOn: today, caseCode: "", summary: "" });
  const [checked, setChecked] = useState(false);
  const { submit, pending, error, setError } = useSubmission();
  const code = (form.caseCode ?? "").trim().toUpperCase();
  const days = daysUntil(today, form.receivedOn);
  const wrong = {
    receivedOn: days >= 0 && days <= 366 ? undefined : f.receivedWrong,
    caseCode: !code || /^SC-[A-Z0-9]{5}$/.test(code) ? undefined : f.caseCodeWrong,
    summary: words(form.summary),
  };
  const errorOf = (field: keyof typeof wrong) => (checked ? wrong[field] : undefined) ?? fieldError(error, field);

  function change(next: Partial<NewDataRequest>) {
    setForm({ ...form, ...next });
    setError(null);
  }

  function send(e: FormEvent) {
    e.preventDefault();
    setChecked(true);
    if (Object.values(wrong).some(Boolean)) return;
    const body: NewDataRequest = { ...form, caseCode: code || undefined, summary: form.summary.trim() };
    submit(body, (key) => addDataRequestAction(body, key), onSaved);
  }

  return (
    <DialogForm id="data-request" title={q.add} body={d.noNumbers} send={f.send} pending={pending} refusal={error && !(["receivedOn", "caseCode", "summary"] as const).some(errorOf) ? problemText(error) : null} onSubmit={send} onClose={onClose}>
      <Field id="data-kind" label={f.kind}>
        <select id="data-kind" value={form.kind} onChange={(e) => change({ kind: DATA_REQUEST_KINDS.find((kind) => kind === e.target.value) ?? "OTHER" })} className={`${cls.input} pr-8`}>
          {DATA_REQUEST_KINDS.map((kind) => (
            <option key={kind} value={kind}>
              {q.kind[kind]}
            </option>
          ))}
        </select>
      </Field>
      <Field id="data-received" label={f.receivedOn} error={errorOf("receivedOn")}>
        <input id="data-received" type="date" max={today} value={form.receivedOn} onChange={(e) => change({ receivedOn: e.target.value })} aria-invalid={!!errorOf("receivedOn") || undefined} aria-describedby={describedBy("data-received", errorOf("receivedOn"))} className={cls.input} />
      </Field>
      <Field id="data-case" label={f.caseCode} error={errorOf("caseCode")}>
        <input id="data-case" autoComplete="off" maxLength={10} value={form.caseCode ?? ""} onChange={(e) => change({ caseCode: e.target.value })} aria-invalid={!!errorOf("caseCode") || undefined} aria-describedby={describedBy("data-case", errorOf("caseCode"))} className={cls.input} />
      </Field>
      <Words id="data-summary" label={f.summary} max={500} value={form.summary} onChange={(summary) => change({ summary })} error={errorOf("summary")} />
    </DialogForm>
  );
}

function AnswerDialog({ request, onClose, onSaved }: DialogProps & { request: DataRequest }) {
  const f = q.close;
  const [status, setStatus] = useState<DataRequestAnswer["status"]>("DONE");
  const [outcome, setOutcome] = useState("");
  const [checked, setChecked] = useState(false);
  const { submit, pending, error } = useSubmission();
  const outcomeError = (checked ? words(outcome) : undefined) ?? fieldError(error, "outcome");

  function send(e: FormEvent) {
    e.preventDefault();
    setChecked(true);
    if (words(outcome)) return;
    const body = { status, outcome: outcome.trim() };
    submit(body, (key) => answerDataRequestAction(request.id, body, key), onSaved);
  }

  return (
    <DialogForm id="data-answer" title={[q.kind[request.kind], request.caseCode].filter(Boolean).join(" · ")} body={request.summary} send={f.send} note={f.final} pending={pending} refusal={error && !outcomeError ? problemText(error) : null} onSubmit={send} onClose={onClose}>
      <Field id="data-how" label={f.how}>
        <select id="data-how" value={status} onChange={(e) => setStatus(e.target.value === "REFUSED" ? "REFUSED" : "DONE")} className={`${cls.input} pr-8`}>
          <option value="DONE">{q.status.DONE}</option>
          <option value="REFUSED">{q.status.REFUSED}</option>
        </select>
      </Field>
      <Words id="data-outcome" label={f.outcome} max={1000} value={outcome} onChange={setOutcome} error={outcomeError} />
    </DialogForm>
  );
}

/** Frame of the dialogs of this page. */
export function DialogForm({ id, title, body, send, note, pending, refusal, onSubmit, onClose, children }: { id: string; title: string; body: string; send: string; note?: string; pending: boolean; refusal: string | null; onSubmit: (e: FormEvent) => void; onClose: () => void; children: React.ReactNode }) {
  return (
    <Modal open onClose={onClose} labelledBy={`${id}-title`}>
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
        <div className="flex flex-col gap-1.5">
          <h2 id={`${id}-title`} className="text-base font-bold">
            {title}
          </h2>
          <p className="text-[13px] break-words text-muted">{body}</p>
        </div>
        {children}
        {refusal ? <ErrorBanner>{refusal}</ErrorBanner> : null}
        <div className="flex flex-wrap items-center justify-end gap-2">
          {note ? <span className="mr-auto text-xs text-muted">{note}</span> : null}
          <button type="button" onClick={onClose} className={wideSecondary}>
            {t.common.cancel}
          </button>
          <button type="submit" disabled={pending} className={cls.btnPrimary}>
            {pending ? t.common.saving : send}
          </button>
        </div>
      </form>
    </Modal>
  );
}

export function Words({ id, label, max, value, onChange, error }: { id: string; label: string; max: number; value: string; onChange: (text: string) => void; error?: string }) {
  return (
    <Field id={id} label={label} error={error}>
      <textarea id={id} rows={2} maxLength={max} value={value} onChange={(e) => onChange(e.target.value)} aria-invalid={!!error || undefined} aria-describedby={describedBy(id, error)} className={`${cls.input} h-auto py-2`} />
    </Field>
  );
}
