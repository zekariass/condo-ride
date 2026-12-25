"use client";

import { Plus } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState } from "react";

import { Modal } from "@/components/modal";
import { Card, cls } from "@/components/ui";
import { saveDistanceRuleAction, type SaveResult } from "@/lib/actions/pricing";
import { CATEGORY_CODES, type DistanceRule } from "@/lib/api-types-m3a";
import { birr, formatBirr, inputMinor, parseHundredths } from "@/lib/money";
import {
  baselineOf,
  distanceFare,
  distanceRuleStamp,
  distanceTerms,
  inEffectAt,
  isOpen,
  newestFirst,
  nextAfter,
  type DistanceTerms,
} from "@/lib/pricing";
import type { PricingAccess } from "@/lib/roles";
import { categoryLabel, t } from "@/lib/strings";

import { AmountField, Difference, NoteField, NoticeBanner, PhaseBadge, startFrom, StartField, startIso, TitledBanner, type Notice } from "./parts";
import { CompareTable, DIALOG, EditorActions, ReviewDialog, type CompareRow } from "./rule-dialogs";
import { amountError, stepError, whenText } from "./text";

const p = t.pricing;
const d = p.distance;

const TRIPS = [
  [5, 15],
  [10, 30],
  [20, 50],
] as const;

const FIELDS = [
  ["base", d.base],
  ["perKm", d.perKm],
  ["perMinute", d.perMinute],
  ["min", d.min],
  ["max", d.max],
  ["step", d.step],
] as const satisfies readonly (readonly [keyof DistanceTerms, string])[];

/** API field name of each term, for server errors. */
const API_FIELD: Record<keyof DistanceTerms, string> = { base: "base", perKm: "perKm", perMinute: "perMinute", min: "minFare", max: "maxFare", step: "roundingStepMinor" };

const row = (label: string, before: number | undefined, after: number): CompareRow => ({
  label,
  now: before === undefined ? "—" : formatBirr(before),
  next: formatBirr(after),
  diff: before === undefined ? null : <Difference from={before} to={after} />,
  same: before === after,
});

const example = (terms: DistanceTerms, [km, min]: readonly [number, number]) => distanceFare(terms, km * 1000, min * 60);

const exampleRows = (before: DistanceTerms | undefined, after: DistanceTerms): CompareRow[] =>
  TRIPS.map((trip) => row(d.trip(trip[0], trip[1]), before && example(before, trip), example(after, trip)));

const TAB = "/pricing?tab=distance";

/** A07a · Distance rules per vehicle category (Figma 72:3302). `openId` comes from the URL, so a review can be linked. */
export function DistanceRules({ rules, openId, now, access }: { rules: DistanceRule[]; openId?: string; now: number; access: PricingAccess }) {
  const router = useRouter();
  const [creating, setCreating] = useState<string | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const codes = [...new Set<string>([...CATEGORY_CODES, ...rules.map((r) => r.categoryCode)])];
  const opened = rules.find((r) => r.id === openId && isOpen(r));
  const scope = opened ? rules.filter((r) => r.categoryCode === opened.categoryCode) : [];
  const baseline = opened && baselineOf(opened, scope, now);

  const close = () => {
    setCreating(null);
    if (openId) router.replace(TAB, { scroll: false });
  };
  const show = (id: string) => {
    setNotice(null);
    router.push(`${TAB}&rule=${encodeURIComponent(id)}`, { scroll: false });
  };
  const saved = (n: Notice) => {
    setNotice(n);
    close();
  };

  return (
    <div className="flex flex-col gap-4">
      <TitledBanner tone="info" title={d.title}>
        {d.intro}
      </TitledBanner>
      <NoticeBanner notice={notice} />
      {codes.map((code) => {
        const own = newestFirst(rules.filter((r) => r.categoryCode === code));
        const live = inEffectAt(own, now);
        const open = own.find(isOpen);
        return (
          <Card key={code} className="flex flex-col gap-3 p-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-col gap-0.5">
                <h2 className="text-base font-bold">{categoryLabel(code)}</h2>
                <p className="text-xs text-muted">{live ? d.exampleNow(d.trip(TRIPS[1][0], TRIPS[1][1]), formatBirr(example(distanceTerms(live), TRIPS[1]))) : d.none}</p>
              </div>
              {open ? (
                <button type="button" className={`${cls.btnSecondary} h-10 text-[13px]`} onClick={() => show(open.id)}>
                  {open.status === "DRAFT" && access.edit ? p.approvals.edit : open.status === "PENDING_APPROVAL" && access.approve ? p.approvals.review : p.approvals.open}
                </button>
              ) : access.edit ? (
                <button type="button" className={`${cls.btnSecondary} h-10 text-[13px]`} onClick={() => (setNotice(null), setCreating(code))}>
                  <Plus size={16} aria-hidden />
                  {p.form.newDraft}
                </button>
              ) : null}
            </div>
            {own.length ? (
              <div className="overflow-x-auto rounded-control border border-line">
                <table className="w-full text-left text-[13px] tabular-nums">
                  <thead className="bg-canvas text-xs text-muted">
                    <tr>
                      {[p.fares.versions, d.applies, ...FIELDS.map(([, label]) => label)].map((h) => (
                        <th key={h} scope="col" className="px-3.5 py-2.5 font-medium whitespace-nowrap">
                          {h}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {own.map((r) => {
                      const terms = distanceTerms(r);
                      return (
                        <tr key={r.id} className="border-t border-line">
                          <th scope="row" className="px-3.5 py-2.5 font-semibold whitespace-nowrap">
                            <span className="mr-2">{p.version(r.version)}</span>
                            <PhaseBadge rule={r} now={now} />
                          </th>
                          <td className="px-3.5 py-2.5">{whenText(r, now)}</td>
                          {FIELDS.map(([key]) => (
                            <td key={key} className="px-3.5 py-2.5 whitespace-nowrap">
                              {formatBirr(terms[key])}
                            </td>
                          ))}
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            ) : null}
          </Card>
        );
      })}

      {opened && (opened.status !== "DRAFT" || !access.edit) ? (
        <ReviewDialog
          kind="distance-rules"
          rule={opened}
          baseline={baseline}
          following={nextAfter(opened, scope, now)}
          title={d.dialog(categoryLabel(opened.categoryCode), opened.version)}
          rows={[
            ...FIELDS.map(([key, label]) => row(label, baseline && distanceTerms(baseline)[key], distanceTerms(opened)[key])),
            ...exampleRows(baseline && distanceTerms(baseline), distanceTerms(opened)).map((x) => ({ ...x, label: `${d.example}: ${x.label}` })),
          ]}
          seen={distanceRuleStamp(opened, scope, now)}
          now={now}
          access={access}
          onClose={close}
          onNotice={setNotice}
        />
      ) : null}
      {opened?.status === "DRAFT" && access.edit ? (
        <Editor key={opened.id} category={opened.categoryCode} rule={opened} baseline={baseline} now={now} onSaved={saved} onClose={close} />
      ) : null}
      {creating ? (
        <Editor key={creating} category={creating} baseline={inEffectAt(rules.filter((r) => r.categoryCode === creating), now)} now={now} onSaved={saved} onClose={close} />
      ) : null}
    </div>
  );
}

function Editor({
  category,
  rule,
  baseline,
  now,
  onSaved,
  onClose,
}: {
  category: string;
  rule?: DistanceRule;
  baseline: DistanceRule | undefined;
  now: number;
  onSaved: (n: Notice) => void;
  onClose: () => void;
}) {
  const source = rule ?? baseline;
  const [text, setText] = useState<Record<keyof DistanceTerms, string>>(() => {
    const terms = source && distanceTerms(source);
    return Object.fromEntries(FIELDS.map(([key]) => [key, terms ? inputMinor(terms[key]) : key === "step" ? "1" : ""])) as Record<keyof DistanceTerms, string>;
  });
  const [start, setStart] = useState(() => startFrom(rule, now));
  const [note, setNote] = useState(rule?.changeNote ?? "");
  const [checked, setChecked] = useState(false);
  const [server, setServer] = useState<Record<string, string>>({});

  const parsed = Object.fromEntries(FIELDS.map(([key]) => [key, parseHundredths(text[key])])) as Record<keyof DistanceTerms, number | null>;
  const errors: Partial<Record<keyof DistanceTerms, string>> = {};
  for (const [key] of FIELDS) {
    const error = key === "step" ? stepError(parsed.step) : amountError(parsed[key], key === "min" || key === "max" ? { fare: true, step: parsed.step } : {});
    if (error) errors[key] = error;
  }
  if (!errors.min && !errors.max && parsed.min! > parsed.max!) errors.max = p.errors.minOverMax;
  const terms = Object.keys(errors).length ? null : (parsed as DistanceTerms);
  const startError = start.onDate && server.effectiveFrom ? server.effectiveFrom : undefined;

  function check(): boolean {
    setChecked(true);
    const late = startIso(start) === null;
    setServer(late ? { effectiveFrom: p.errors.futureStart } : {});
    const bad = FIELDS.find(([key]) => errors[key]);
    if (bad) document.getElementById(`dr-${bad[0]}`)?.focus();
    return !bad && !late;
  }

  async function send(submit: boolean): Promise<SaveResult> {
    const v = terms!;
    const res = await saveDistanceRuleAction(
      rule?.id ?? null,
      {
        categoryCode: category,
        base: birr(v.base),
        perKm: birr(v.perKm),
        perMinute: birr(v.perMinute),
        minFare: birr(v.min),
        maxFare: birr(v.max),
        roundingStepMinor: v.step,
        effectiveFrom: startIso(start) ?? undefined,
        changeNote: note,
      },
      submit,
    );
    if (!res.ok) setServer(res.fieldErrors ?? {});
    return res;
  }

  return (
    <Modal open onClose={onClose} labelledBy="distance-editor-title" className={DIALOG}>
      <div className="flex flex-col gap-4">
        <div className="flex flex-col gap-1">
          <h2 id="distance-editor-title" className="text-base font-bold">
            {rule ? d.dialog(categoryLabel(category), rule.version) : d.dialogNew(categoryLabel(category))}
          </h2>
          <p className="text-[13px] text-muted">{[!rule && baseline ? p.form.copyOf(baseline.version) : null, p.form.notCharged].filter(Boolean).join(" ")}</p>
        </div>
        {rule?.returnReason ? (
          <TitledBanner tone="danger" title={p.review.returnedTitle(rule.returnReason)}>
            {p.review.returnedBody}
          </TitledBanner>
        ) : null}
        <div className="grid items-start gap-3 sm:grid-cols-3">
          {FIELDS.map(([key, label]) => (
            <AmountField
              key={key}
              id={`dr-${key}`}
              label={`${label} (ETB)`}
              value={text[key]}
              onChange={(v) => {
                setText((x) => ({ ...x, [key]: v }));
                setServer({});
              }}
              error={(checked || text[key].trim() ? errors[key] : undefined) ?? server[API_FIELD[key]]}
            />
          ))}
        </div>
        {terms ? <CompareTable caption={d.example} rows={exampleRows(baseline && distanceTerms(baseline), terms)} /> : null}
        <div className="grid items-start gap-3 sm:grid-cols-2">
          <StartField id="dr-start" value={start} onChange={(s) => (setStart(s), setServer({}))} error={startError} />
          <NoteField id="dr-note" value={note} onChange={setNote} />
        </div>
        <EditorActions name={rule ? p.version(rule.version).toLowerCase() : p.form.newDraft.toLowerCase()} check={check} send={send} onSaved={onSaved} onCancel={onClose} />
      </div>
    </Modal>
  );
}
