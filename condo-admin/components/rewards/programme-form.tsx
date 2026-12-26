"use client";

import { useRouter } from "next/navigation";
import { useState, type FormEvent, type HTMLAttributes } from "react";

import { ErrorBanner, wideSecondary } from "@/components/payments/parts";
import { fieldError, useSubmission } from "@/components/payments/use-submission";
import { describedBy, Field } from "@/components/routes/field";
import { Card, cls } from "@/components/ui";
import { problemText } from "@/components/verification/action-dialog";
import { createProgrammeAction, updateProgrammeAction } from "@/lib/actions/rewards";
import { KINDS, METRICS, PERIODS } from "@/lib/api-types-m7c";
import { formatBirr, parseHundredths } from "@/lib/money";
import { audienceOf, inputOf, type FormError, type ProgrammeForm } from "@/lib/rewards";
import { categoryLabel, t, VEHICLE_CATEGORIES } from "@/lib/strings";

const f = t.rewards.form;

type Texts = { [K in keyof ProgrammeForm]: ProgrammeForm[K] extends string ? K : never }[keyof ProgrammeForm];

const wrong = (e: FormError): string => (e.code === "count" ? f.error.count(e.max) : e.code === "amount" ? f.error.amount(formatBirr(e.max)) : f.error[e.code]);

/** A12b (Figma 106:601) · A new draft, or one that is changed. `today` in Addis Ababa. */
export function ProgrammeFormView({
  initial,
  editing,
  routes,
  routesFailed,
  today,
}: {
  initial: ProgrammeForm;
  editing?: { id: string; version: number };
  routes: { id: string; code: string; nameEn: string }[];
  routesFailed: boolean;
  today: string;
}) {
  const router = useRouter();
  const [form, setForm] = useState(initial);
  const { submit, pending, error, setError } = useSubmission();
  const set = (change: Partial<ProgrammeForm>) => setForm((x) => ({ ...x, ...change }));
  const { kind } = form;
  const audience = audienceOf(kind);
  const drivers = audience === "DRIVERS";

  /** The page stays alive behind the next one: it must not come back with what was typed for another programme. */
  const leave = (go: () => void) => {
    setForm(initial);
    setError(null);
    go();
  };

  function send(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const element = e.currentTarget;
    const { input, errors } = inputOf(form, today, parseHundredths);
    if (errors) {
      const fields = Object.fromEntries(Object.entries(errors).map(([field, x]) => [field, wrong(x)]));
      setError({ ok: false, code: "VALIDATION_FAILED", message: t.rewards.title, fieldErrors: fields });
      // The first one from the top, once it says what is wrong.
      requestAnimationFrame(() => element.querySelector<HTMLElement>("[aria-invalid]")?.focus());
      return;
    }
    let id = editing?.id;
    submit(
      input,
      async (key) => {
        const res = editing ? await updateProgrammeAction(editing.id, editing.version, input) : await createProgrammeAction(input, key);
        if (res.ok) id = res.data;
        return res;
      },
      () => leave(() => router.push(`/rewards/${encodeURIComponent(id!)}`)),
    );
  }

  /** A text field with its label, hint and error. */
  const input = (field: Texts, label: string, hint?: string, more: HTMLAttributes<HTMLInputElement> & { type?: string; maxLength?: number; min?: string } = {}) => {
    const problem = fieldError(error, field);
    return (
      <Field id={`p-${field}`} label={label} hint={hint} error={problem}>
        <input
          id={`p-${field}`}
          autoComplete="off"
          value={form[field]}
          onChange={(e) => set({ [field]: e.target.value })}
          aria-invalid={!!problem || undefined}
          aria-describedby={describedBy(`p-${field}`, problem, hint)}
          className={`${cls.input} tabular-nums`}
          {...more}
        />
      </Field>
    );
  };
  const number = (field: Texts, label: string, hint?: string) => input(field, label, hint, { inputMode: "numeric" });
  const money = (field: Texts, label: string, hint?: string) => input(field, label, hint, { inputMode: "decimal" });
  const select = <T extends string>(id: string, label: string, value: T, options: readonly T[], names: Record<T, string>, change: (v: T) => void) => (
    <Field id={id} label={label}>
      <select id={id} value={value} onChange={(e) => change(e.target.value as T)} className={`${cls.input} pr-8`}>
        {options.map((x) => (
          <option key={x} value={x}>
            {names[x]}
          </option>
        ))}
      </select>
    </Field>
  );
  const tick = (label: string, checked: boolean, change: (on: boolean) => void) => (
    <label className="flex items-center gap-2 text-[13px] font-medium">
      <input type="checkbox" checked={checked} onChange={(e) => change(e.target.checked)} className="size-4 shrink-0 accent-teal" />
      {label}
    </label>
  );
  const several = (field: "routeIds" | "vehicleCategories", label: string, hint: string, options: { value: string; label: string }[]) => {
    const problem = fieldError(error, field);
    return (
      <fieldset className="flex min-w-0 flex-col gap-2" aria-describedby={describedBy(`p-${field}`, problem, hint)}>
        <legend className={`${cls.label} mb-2`}>{label}</legend>
        <div className="grid gap-x-6 gap-y-2 sm:grid-cols-2">
          {options.map((x) => (
            <span key={x.value}>
              {tick(x.label, form[field].includes(x.value), (on) => set({ [field]: on ? [...form[field], x.value] : form[field].filter((y) => y !== x.value) }))}
            </span>
          ))}
        </div>
        <p id={`p-${field}-${problem ? "error" : "hint"}`} className={`text-xs ${problem ? "font-medium text-danger" : "text-muted"}`}>
          {problem ?? hint}
        </p>
      </fieldset>
    );
  };

  const pair = "grid gap-4 sm:grid-cols-2";
  const hidden = error && !Object.keys(form).some((field) => fieldError(error, field));
  return (
    <Card className="w-full max-w-190 p-5">
      <form id="programme-form" onSubmit={send} noValidate className="flex flex-col gap-4">
        {input("nameEn", f.nameEn, f.nameHint, { maxLength: 60 })}
        {input("nameAm", f.nameAm, undefined, { maxLength: 60, lang: "am" })}
        {drivers ? (
          <>
            {select("p-metric", f.metric, form.metric, METRICS, f.metrics, (metric) => set({ metric }))}
            <div className={pair}>
              {number("threshold", f.threshold)}
              {select("p-period", f.period, form.period, PERIODS, f.periods, (period) => set({ period }))}
            </div>
            {number("minRiders", f.minRiders, f.minRidersHint)}
          </>
        ) : null}
        {select("p-kind", f.kind, kind, KINDS[audience], f.kinds, (next) => {
          setError(null);
          set({ kind: next, threshold: next === "REFERRAL" && !form.threshold ? "1" : form.threshold });
        })}
        {kind === "CASH_REWARD" ? money("amount", f.amount) : null}
        {kind === "COMMISSION_FREE_JOURNEY" ? (
          <>
            <div className={pair}>
              {number("freeJourneys", f.freeJourneys)}
              {number("validDays", f.validDays)}
            </div>
            {money("maxAmount", f.maxAmount.COMMISSION_FREE_JOURNEY)}
          </>
        ) : null}
        {kind === "CASHBACK" ? (
          <>
            {select("p-cashback", f.cashback, form.ofFare ? "part" : "fixed", ["fixed", "part"], f.cashbacks, (v) => set({ ofFare: v === "part" }))}
            {form.ofFare ? (
              <div className={pair}>
                {number("percent", f.percent)}
                {money("maxAmount", f.maxAmount.CASHBACK)}
              </div>
            ) : (
              money("amount", f.amount)
            )}
          </>
        ) : null}
        {kind === "REFERRAL" ? (
          <>
            {number("threshold", f.friendTrips, f.friendTripsHint)}
            <div className={pair}>
              {money("amount", f.inviter)}
              {money("friendAmount", f.friend)}
            </div>
          </>
        ) : null}
        {drivers ? null : (
          <div className={pair}>
            {number("validDays", f.validDays, f.validOptional)}
            {money("perPersonCap", f.cap, f.capOptional)}
          </div>
        )}
        {kind === "REFERRAL" ? null : several("routeIds", f.routes, routesFailed ? f.routesFailed : f.routesHint, routes.map((x) => ({ value: x.id, label: `${x.code} · ${x.nameEn}` })))}
        {drivers ? several("vehicleCategories", f.vehicles, f.vehiclesHint, [...new Set([...VEHICLE_CATEGORIES, ...initial.vehicleCategories])].map((value) => ({ value, label: categoryLabel(value) }))) : null}
        {kind === "REFERRAL" ? null : tick(f.peakOnly, form.peakOnly, (peakOnly) => set({ peakOnly }))}
        {drivers ? tick(f.stackable, form.stackable, (stackable) => set({ stackable })) : null}
        <div className={pair}>
          {input("startsOn", f.startsOn, undefined, { type: "date" })}
          {input("endsOn", f.endsOn, f.endsHint, { type: "date", min: form.startsOn > today ? form.startsOn : today })}
        </div>
        {money("budget", f.budget, f.budgetHint)}
        {hidden ? <ErrorBanner>{Object.values(error.fieldErrors ?? {})[0] ?? problemText(error)}</ErrorBanner> : null}
        <div className="flex flex-wrap justify-end gap-2">
          <button type="button" onClick={() => leave(() => router.back())} className={wideSecondary}>
            {t.common.cancel}
          </button>
          <button type="submit" disabled={pending} className={cls.btnPrimary}>
            {pending ? t.common.saving : f.save}
          </button>
        </div>
      </form>
    </Card>
  );
}
