"use client";

import { useState, type FormEvent } from "react";

import { Modal } from "@/components/modal";
import { cell, Facts, SectionTitle, Table, TwoLines, wideSecondary } from "@/components/payments/parts";
import { fieldError, useSubmission } from "@/components/payments/use-submission";
import { NoticeBanner, type Notice } from "@/components/pricing/parts";
import { Field } from "@/components/routes/field";
import { Card, cls, EmptyState, ErrorState } from "@/components/ui";
import { problemText } from "@/components/verification/action-dialog";
import { Pill } from "@/components/verification/badges";
import { LoadMore, usePaged } from "@/components/verification/list-parts";
import { addDataBreachAction, changeDataBreachAction, dataBreachesAction } from "@/lib/actions/settings";
import type { DataBreach, DataBreachPage } from "@/lib/api-types-m7f";
import { addisLocalToIso, formatAddisDate, formatAddisDateTime, isoToAddisLocal } from "@/lib/format";
import { breachEntry, breachErrors, breachForm, hoursUntil, type Told } from "@/lib/settings";
import { t } from "@/lib/strings";

import { DialogForm, Words } from "./data-requests";

const d = t.dataProtection;
const b = d.breaches;

/** A14b · The register of breaches (Figma 113:693). */
export function Breaches({ first, error, now }: { first: DataBreachPage | null; error: string | null; now: number }) {
  const { items, hasMore, loadMore, loading, error: moreError } = usePaged<DataBreach>(first, dataBreachesAction);
  const [dialog, setDialog] = useState<"add" | DataBreach | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const show = (next: typeof dialog) => {
    setNotice(null);
    setDialog(next);
  };
  const close = () => setDialog(null);
  return (
    <section className="flex flex-col gap-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <SectionTitle title={b.title} body={b.body} />
        <button type="button" onClick={() => show("add")} className={cls.btnPrimary}>
          {b.add}
        </button>
      </div>
      <NoticeBanner notice={notice} />
      <Card className="overflow-hidden">
        {error ? (
          <ErrorState message={error} />
        ) : !items.length ? (
          <EmptyState message={b.empty} />
        ) : (
          <>
            <Table head={Object.values(b.col)} hiddenLast flush>
              {items.map((x) => (
                <tr key={x.id} className="border-t border-line align-top">
                  <th scope="row" className={`${cell} min-w-60 font-normal break-words`}>
                    <TwoLines top={x.whatHappened} sub={x.affected} />
                  </th>
                  <td className={`${cell} whitespace-nowrap`}>{formatAddisDateTime(x.knownSince)}</td>
                  <td className={cell}>
                    <Authority breach={x} now={now} />
                  </td>
                  <td className={cell}>
                    <Pill tone={x.closedAt ? "success" : "danger"}>{x.closedAt ? b.closed : b.open}</Pill>
                  </td>
                  <td className={`${cell} text-right`}>
                    <button type="button" onClick={() => show(x)} aria-label={x.closedAt ? b.readLabel(x.whatHappened) : b.changeLabel(x.whatHappened)} className={cls.btnSecondary}>
                      {x.closedAt ? b.read : b.change}
                    </button>
                  </td>
                </tr>
              ))}
            </Table>
            <LoadMore shown={d.showing(items.length)} label={d.more} hasMore={hasMore} loading={loading} error={moreError} onMore={loadMore} />
          </>
        )}
      </Card>
      {dialog && dialog !== "add" && dialog.closedAt ? (
        <ReadDialog breach={dialog} onClose={close} />
      ) : dialog ? (
        <BreachDialog
          breach={dialog === "add" ? null : dialog}
          now={now}
          onClose={close}
          onSaved={() => {
            setNotice({ tone: "success", text: b.form.saved });
            close();
          }}
        />
      ) : null}
    </section>
  );
}

function Authority({ breach, now }: { breach: DataBreach; now: number }) {
  if (breach.authorityToldAt) return <TwoLines top={b.toldOn(formatAddisDate(breach.authorityToldAt))} />;
  if (breach.authorityNotTold) return <TwoLines top={b.notTold} sub={breach.authorityNotTold} />;
  return <TwoLines top={<span className="text-danger">{b.tellBy(formatAddisDateTime(breach.tellBy))}</span>} sub={d.hoursLeft(hoursUntil(breach.tellBy, now))} />;
}

function BreachDialog({ breach, now, onClose, onSaved }: { breach: DataBreach | null; now: number; onClose: () => void; onSaved: () => void }) {
  const f = b.form;
  const [form, setForm] = useState(() => breachForm(breach, isoToAddisLocal(new Date(now).toISOString()), isoToAddisLocal));
  const [close, setClose] = useState(false);
  const [checked, setChecked] = useState(false);
  const [sentAt, setSentAt] = useState(now);
  const { submit, pending, error, setError } = useSubmission();
  const wrong = breachErrors(form, close, sentAt, addisLocalToIso);

  /** The API names the member; the form has one place for "told on" and "why not". */
  const errorOf = (field: keyof typeof form) => {
    const own = checked ? wrong[field] : undefined;
    if (own) return f.wrong[own];
    return field === "authority" || field === "people" ? (fieldError(error, `entry.${field}ToldAt`) ?? fieldError(error, `entry.${field}NotTold`) ?? fieldError(error, `${field}ToldAt`) ?? fieldError(error, `${field}NotTold`)) : (fieldError(error, field) ?? fieldError(error, `entry.${field}`));
  };

  function change(next: Partial<typeof form>) {
    setForm({ ...form, ...next });
    setError(null);
  }

  function send(e: FormEvent) {
    e.preventDefault();
    const at = Date.now();
    setChecked(true);
    setSentAt(at);
    if (Object.keys(breachErrors(form, close, at, addisLocalToIso)).length) return;
    const entry = breachEntry(form, addisLocalToIso);
    const body = { entry, close, version: breach?.version ?? 0 };
    submit(body, (key) => (breach ? changeDataBreachAction(breach.id, body) : addDataBreachAction(entry, key)), onSaved);
  }

  const refusal = error && !(Object.keys(form) as (keyof typeof form)[]).some(errorOf) ? problemText(error) : null;
  return (
    <DialogForm id="breach" title={breach ? f.changeTitle : f.addTitle} body={f.body} send={close ? b.done : t.common.save} pending={pending} refusal={refusal} onSubmit={send} onClose={onClose}>
      <Field id="breach-since" label={f.knownSince} error={errorOf("knownSince")} hint={t.common.addisTime}>
        <input id="breach-since" type="datetime-local" value={form.knownSince} onChange={(e) => change({ knownSince: e.target.value })} aria-invalid={!!errorOf("knownSince") || undefined} aria-describedby={errorOf("knownSince") ? "breach-since-error" : "breach-since-hint"} className={cls.input} />
      </Field>
      <Words id="breach-what" label={f.whatHappened} max={1000} value={form.whatHappened} onChange={(whatHappened) => change({ whatHappened })} error={errorOf("whatHappened")} />
      <Words id="breach-affected" label={f.affected} max={1000} value={form.affected} onChange={(affected) => change({ affected })} error={errorOf("affected")} />
      <Words id="breach-measures" label={f.measures} max={2000} value={form.measures} onChange={(measures) => change({ measures })} error={errorOf("measures")} />
      <ToldField id="breach-authority" question={f.authority} value={form.authority} onChange={(authority) => change({ authority })} error={errorOf("authority")} />
      <ToldField id="breach-people" question={f.people} value={form.people} onChange={(people) => change({ people })} error={errorOf("people")} />
      {breach ? (
        <label className="flex items-start gap-2 text-[13px] font-medium">
          <input type="checkbox" checked={close} onChange={(e) => setClose(e.target.checked)} className="mt-0.5 size-4 accent-teal" />
          {f.close}
        </label>
      ) : null}
    </DialogForm>
  );
}

function ToldField({ id, question, value, onChange, error }: { id: string; question: string; value: Told; onChange: (told: Told) => void; error?: string }) {
  const f = b.form;
  const shared = { "aria-invalid": !!error || undefined, "aria-describedby": error ? `${id}-error` : undefined, className: cls.input };
  return (
    <fieldset className="flex min-w-0 flex-col gap-1.5" aria-describedby={error ? `${id}-error` : undefined}>
      <legend className={`${cls.label} mb-1.5`}>{question}</legend>
      <div className="flex flex-wrap gap-x-4 gap-y-2 text-[13px]">
        {(Object.keys(f.how) as Told["how"][]).map((how) => (
          <label key={how} className="inline-flex items-center gap-1.5 font-medium">
            <input type="radio" name={id} checked={value.how === how} onChange={() => onChange({ ...value, how })} className="size-4 accent-teal" />
            {f.how[how]}
          </label>
        ))}
      </div>
      {value.how === "TOLD" ? <input type="datetime-local" aria-label={f.at(question)} value={value.at} onChange={(e) => onChange({ ...value, at: e.target.value })} {...shared} /> : null}
      {value.how === "NOT_NEEDED" ? <input aria-label={f.why(question)} maxLength={500} value={value.why} onChange={(e) => onChange({ ...value, why: e.target.value })} {...shared} /> : null}
      {error ? (
        <p id={`${id}-error`} className="text-xs font-medium text-danger">
          {error}
        </p>
      ) : null}
    </fieldset>
  );
}

function ReadDialog({ breach, onClose }: { breach: DataBreach; onClose: () => void }) {
  const f = b.form;
  const told = (at?: string | null, why?: string | null) => (at ? formatAddisDateTime(at) : [b.notTold, why].filter(Boolean).join(": "));
  return (
    <Modal open onClose={onClose} labelledBy="breach-read-title">
      <div className="flex flex-col gap-4">
        <h2 id="breach-read-title" className="text-base font-bold">
          {f.readTitle}
        </h2>
        <Facts
          rows={[
            [f.knownSince, formatAddisDateTime(breach.knownSince)],
            [f.whatHappened, breach.whatHappened],
            [f.affected, breach.affected],
            [f.measures, breach.measures ?? "—"],
            [f.authority, told(breach.authorityToldAt, breach.authorityNotTold)],
            [f.people, told(breach.peopleToldAt, breach.peopleNotTold)],
          ]}
        />
        {breach.closedBy && breach.closedAt ? <p className="text-xs text-muted">{b.closedOn(breach.closedBy.name, formatAddisDateTime(breach.closedAt))}</p> : null}
        <button type="button" onClick={onClose} className={`${wideSecondary} self-end`}>
          {t.rules.close}
        </button>
      </div>
    </Modal>
  );
}
