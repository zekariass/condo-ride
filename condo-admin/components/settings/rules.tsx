"use client";

import { useEffect, useState, type FormEvent } from "react";

import { Modal } from "@/components/modal";
import { ErrorBanner, SectionTitle, wideSecondary } from "@/components/payments/parts";
import { fieldError, useSubmission } from "@/components/payments/use-submission";
import { NoticeBanner, type Notice } from "@/components/pricing/parts";
import { RoleNote } from "@/components/role-gate";
import { describedBy, Field } from "@/components/routes/field";
import { Banner, Card, cls } from "@/components/ui";
import { problemText } from "@/components/verification/action-dialog";
import { changeRuleAction, ruleVersionsAction } from "@/lib/actions/settings";
import type { Rule, RuleValue, RuleVersion } from "@/lib/api-types-m7f";
import { formatAddisDateTime } from "@/lib/format";
import { rolesNeeded } from "@/lib/roles";
import { inColumns, wholeWithin } from "@/lib/settings";
import { RULE_TEXT, t } from "@/lib/strings";

const r = t.rules;

const titleOf = (rule: Rule) => RULE_TEXT[rule.key]?.title ?? rule.key;
const labelOf = (rule: Rule, name: string) => RULE_TEXT[rule.key]?.fields[name]?.label ?? name;

function shown(rule: Rule, value: RuleValue, n: number): string {
  const suffix = RULE_TEXT[rule.key]?.fields[value.name]?.suffix;
  return r.unit[value.unit](n) + (suffix ? ` ${suffix}` : "");
}

type Open = { rule: Rule; what: "change" | "earlier" };

/** A14 · What the app works with, one card per rule (Figma 113:77). */
export function Rules({ rules, mayChange }: { rules: Rule[]; mayChange: boolean }) {
  const [open, setOpen] = useState<Open | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const show = (next: Open) => {
    setNotice(null);
    setOpen(next);
  };
  return (
    <div className="flex flex-col gap-4">
      {mayChange ? (
        <Banner tone="info">
          <span>{r.promise}</span>
        </Banner>
      ) : (
        <RoleNote title={r.readOnly} body={r.readOnlyBody(rolesNeeded("rules.change"))} />
      )}
      <NoticeBanner notice={notice} />
      <div className="grid grid-cols-1 items-start gap-4 xl:grid-cols-2">
        {inColumns(rules).map((column, i) => (
          <div key={i} className="flex min-w-0 flex-col gap-4">
            {column.map((rule) => (
              <RuleCard key={rule.key} rule={rule} onChange={mayChange ? () => show({ rule, what: "change" }) : undefined} onEarlier={() => show({ rule, what: "earlier" })} />
            ))}
          </div>
        ))}
      </div>
      {open?.what === "change" ? (
        <ChangeDialog
          rule={open.rule}
          onClose={() => setOpen(null)}
          onSaved={() => {
            setNotice({ tone: "success", text: r.saved(titleOf(open.rule)) });
            setOpen(null);
          }}
        />
      ) : null}
      {open?.what === "earlier" ? <EarlierDialog rule={open.rule} onClose={() => setOpen(null)} /> : null}
    </div>
  );
}

function RuleCard({ rule, onChange, onEarlier }: { rule: Rule; onChange?: () => void; onEarlier: () => void }) {
  return (
    <Card className="flex flex-col gap-3 p-4.5">
      <div className="flex items-start justify-between gap-4">
        <SectionTitle title={titleOf(rule)} body={RULE_TEXT[rule.key]?.body} />
        {onChange ? (
          <button type="button" onClick={onChange} aria-label={r.changeLabel(titleOf(rule))} className={cls.btnSecondary}>
            {r.change}
          </button>
        ) : null}
      </div>
      <dl className="flex flex-col gap-2.5 text-[13px]">
        {rule.values.map((value) => (
          <div key={value.name} className="flex items-baseline justify-between gap-6">
            <dt className="text-muted">{labelOf(rule, value.name)}</dt>
            <dd className="text-right font-semibold">
              {value.value !== value.usual ? <span className="mr-2 text-xs font-normal text-muted">{r.usually(r.unit[value.unit](value.usual))}</span> : null}
              {shown(rule, value, value.value)}
            </dd>
          </div>
        ))}
      </dl>
      {rule.changedBy && rule.changedAt ? (
        <p className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted">
          <span>{r.version(rule.version, rule.changedBy.name, formatAddisDateTime(rule.changedAt))}</span>
          <button type="button" onClick={onEarlier} className="font-semibold text-teal hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
            {r.earlier}
          </button>
        </p>
      ) : (
        <p className="text-xs text-muted">{r.neverChanged}</p>
      )}
    </Card>
  );
}

const typed = (rule: Rule, pick: (v: RuleValue) => number) => Object.fromEntries(rule.values.map((v) => [v.name, String(pick(v))]));

function ChangeDialog({ rule, onClose, onSaved }: { rule: Rule; onClose: () => void; onSaved: () => void }) {
  // What was on the screen when the dialog opened: another person's change meanwhile is refused, not overwritten.
  const [values, setValues] = useState(() => typed(rule, (v) => v.value));
  const [reason, setReason] = useState("");
  const [checked, setChecked] = useState(false);
  const { submit, pending, error, setError } = useSubmission();
  const numbers = rule.values.map((v) => ({ ...v, wanted: wholeWithin(values[v.name], v.min, v.max) }));
  const same = numbers.every((v) => v.wanted === v.value);
  const reasonWrong = reason.trim().length < 5 || reason.trim().length > 500;
  const wrong = numbers.some((v) => v.wanted === null) || same || reasonWrong;

  function change(name: string, text: string) {
    setValues({ ...values, [name]: text });
    setError(null);
  }

  function save(e: FormEvent) {
    e.preventDefault();
    setChecked(true);
    if (wrong) return;
    const body = { version: rule.version, values: Object.fromEntries(numbers.map((v) => [v.name, v.wanted ?? v.value])), reason: reason.trim() };
    submit(body, () => changeRuleAction(rule.key, body), onSaved);
  }

  const errorOf = (v: (typeof numbers)[number]) => (checked && v.wanted === null ? r.outside(v.min, v.max) : fieldError(error, `values.${v.name}`));
  const reasonError = checked && reasonWrong ? r.whyLength : fieldError(error, "reason");
  const refused = error && !numbers.some(errorOf) && !reasonError ? (fieldError(error, "values") ?? problemText(error)) : null;
  return (
    <Modal open onClose={onClose} labelledBy="rule-title">
      <form onSubmit={save} noValidate className="flex flex-col gap-4">
        <div className="flex flex-col gap-1.5">
          <h2 id="rule-title" className="text-base font-bold">
            {titleOf(rule)}
          </h2>
          <p className="text-[13px] text-muted">{RULE_TEXT[rule.key]?.dialog}</p>
        </div>
        {numbers.map((v) => {
          const id = `rule-${v.name}`;
          const text = RULE_TEXT[rule.key]?.fields[v.name];
          const hint = v.unit === "SWITCH" ? undefined : r.limits(v.min, v.max, v.usual) + (text?.promised ? ` ${r.termsAllow}` : "");
          const shared = { id, value: values[v.name], "aria-invalid": !!errorOf(v) || undefined, "aria-describedby": describedBy(id, errorOf(v), hint) };
          return (
            <Field key={v.name} id={id} label={text?.input ?? v.name} error={errorOf(v)} hint={hint}>
              {v.unit === "SWITCH" ? (
                <select {...shared} onChange={(e) => change(v.name, e.target.value)} className={`${cls.input} pr-8`}>
                  <option value="1">{r.yes}</option>
                  <option value="0">{r.no}</option>
                </select>
              ) : (
                <input {...shared} inputMode="numeric" autoComplete="off" maxLength={6} onChange={(e) => change(v.name, e.target.value)} className={`${cls.input} tabular-nums`} />
              )}
            </Field>
          );
        })}
        {rule.values.some((v) => values[v.name] !== String(v.usual)) ? (
          <button type="button" onClick={() => setValues(typed(rule, (v) => v.usual))} className={`${cls.btnSecondary} self-start`}>
            {r.useUsual}
          </button>
        ) : null}
        <Field id="rule-reason" label={r.why} error={reasonError} hint={r.whyHint}>
          <textarea
            id="rule-reason"
            rows={2}
            maxLength={500}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            aria-invalid={!!reasonError || undefined}
            aria-describedby={describedBy("rule-reason", reasonError, r.whyHint)}
            className={`${cls.input} h-auto py-2`}
          />
        </Field>
        {checked && same ? <ErrorBanner>{r.same}</ErrorBanner> : refused ? <ErrorBanner>{refused}</ErrorBanner> : null}
        <div className="flex justify-end gap-2">
          <button type="button" onClick={onClose} className={wideSecondary}>
            {t.common.cancel}
          </button>
          <button type="submit" disabled={pending} className={cls.btnPrimary}>
            {pending ? t.common.saving : t.common.save}
          </button>
        </div>
      </form>
    </Modal>
  );
}

function EarlierDialog({ rule, onClose }: { rule: Rule; onClose: () => void }) {
  return (
    <Modal open onClose={onClose} labelledBy="earlier-title">
      <div className="flex flex-col gap-4">
        <h2 id="earlier-title" className="text-base font-bold">
          {r.earlierTitle(titleOf(rule))}
        </h2>
        <Versions rule={rule} />
        <button type="button" onClick={onClose} className={`${wideSecondary} self-end`}>
          {r.close}
        </button>
      </div>
    </Modal>
  );
}

function Versions({ rule }: { rule: Rule }) {
  const [answer, setAnswer] = useState<Awaited<ReturnType<typeof ruleVersionsAction>> | null>(null);
  useEffect(() => {
    let gone = false;
    ruleVersionsAction(rule.key).then(
      (res) => !gone && setAnswer(res),
      () => !gone && setAnswer({ ok: false, code: "NETWORK_ERROR", message: t.errors.loadFailed }),
    );
    return () => {
      gone = true;
    };
  }, [rule.key]);
  if (!answer) return <p className="text-[13px] text-muted">{t.common.loading}</p>;
  if (!answer.ok) return <ErrorBanner>{problemText(answer)}</ErrorBanner>;
  return (
    <ol className="flex flex-col divide-y divide-line">
      {answer.data.map((version) => (
        <Version key={version.version} rule={rule} version={version} />
      ))}
    </ol>
  );
}

function Version({ rule, version }: { rule: Rule; version: RuleVersion }) {
  return (
    <li className="flex flex-col gap-1 py-3 text-[13px] first:pt-0 last:pb-0">
      <span className="text-xs text-muted">{r.version(version.version, version.changedBy.name, formatAddisDateTime(version.changedAt))}</span>
      <span className="font-semibold">{version.reason}</span>
      <ul className="text-muted">
        {rule.values
          .filter((v) => version.values[v.name] !== undefined)
          .map((v) => (
            <li key={v.name}>
              {labelOf(rule, v.name)}: {shown(rule, v, version.values[v.name])}
            </li>
          ))}
      </ul>
    </li>
  );
}
