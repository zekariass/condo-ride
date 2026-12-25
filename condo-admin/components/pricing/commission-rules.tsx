"use client";

import { Plus } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState } from "react";

import { Modal } from "@/components/modal";
import { Field } from "@/components/routes/field";
import { Card, cls, EmptyState } from "@/components/ui";
import { saveCommissionRuleAction, type SaveResult } from "@/lib/actions/pricing";
import { CATEGORY_CODES, type CommissionRule, type CommissionScope } from "@/lib/api-types-m3a";
import { birr, formatBirr, formatBps, inputMinor, parseHundredths } from "@/lib/money";
import { baselineOf, commissionOn, commissionRuleStamp, inEffectAt, isOpen, nextAfter, sameCommissionScope } from "@/lib/pricing";
import type { PricingAccess } from "@/lib/roles";
import { categoryLabel, t } from "@/lib/strings";

import { AmountField, Difference, NoteField, NoticeBanner, PhaseBadge, startFrom, StartField, startIso, TitledBanner, type Notice } from "./parts";
import { DIALOG, EditorActions, ReviewDialog, type CompareRow } from "./rule-dialogs";
import { amountError, scopeName, whenText, type RouteOption } from "./text";

const p = t.pricing;
const c = p.commission;

/** Booking total used in the worked example, 45 birr. */
const SAMPLE_FARE = 4500;
const SCOPE_ORDER: Record<CommissionScope, number> = { GLOBAL: 0, CATEGORY: 1, ROUTE: 2 };
const TAB = "/pricing?tab=commission";

const fixedOf = (r: CommissionRule | undefined) => r?.fixed?.amountMinor ?? 0;
const rateText = (r: CommissionRule) => `${formatBps(r.rateBps)}${fixedOf(r) ? ` + ${formatBirr(fixedOf(r))}` : ""}`;

function rows(before: CommissionRule | undefined, after: CommissionRule): CompareRow[] {
  const cut = (r: CommissionRule) => commissionOn(SAMPLE_FARE, r.rateBps, fixedOf(r));
  const money = (label: string, a: number | undefined, b: number): CompareRow => ({
    label,
    now: a === undefined ? "—" : formatBirr(a),
    next: formatBirr(b),
    diff: a === undefined ? null : <Difference from={a} to={b} />,
    same: a === b,
  });
  return [
    {
      label: c.rateRow,
      now: before ? formatBps(before.rateBps) : "—",
      next: formatBps(after.rateBps),
      diff: before ? <Difference from={before.rateBps} to={after.rateBps} format={formatBps} /> : null,
      same: before?.rateBps === after.rateBps,
    },
    money(c.fixedRow, before && fixedOf(before), fixedOf(after)),
    money(`${c.example}: ${formatBirr(SAMPLE_FARE)}`, before && cut(before), cut(after)),
  ];
}

/** A07b · Commission rules by scope (Figma 72:3608). */
export function CommissionRules({ rules, routes, openId, now, access }: { rules: CommissionRule[]; routes: RouteOption[]; openId?: string; now: number; access: PricingAccess }) {
  const router = useRouter();
  const [creating, setCreating] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);
  const opened = rules.find((r) => r.id === openId && isOpen(r));
  const scope = opened ? rules.filter((r) => sameCommissionScope(r, opened)) : [];
  const baseline = opened && baselineOf(opened, scope, now);
  const sorted = rules.toSorted((a, b) => SCOPE_ORDER[a.scopeType] - SCOPE_ORDER[b.scopeType] || (a.scopeRef ?? "").localeCompare(b.scopeRef ?? "") || b.version - a.version);

  const close = () => {
    setCreating(false);
    if (openId) router.replace(TAB, { scroll: false });
  };
  const show = (id: string) => {
    setNotice(null);
    setCreating(false);
    router.push(`${TAB}&rule=${encodeURIComponent(id)}`, { scroll: false });
  };
  const saved = (n: Notice) => {
    setNotice(n);
    close();
  };

  return (
    <div className="flex flex-col gap-4">
      <TitledBanner tone="info" title={c.title}>
        {c.intro}
      </TitledBanner>
      <NoticeBanner notice={notice} />
      <Card className="flex flex-col gap-3 p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-col gap-0.5">
            <h2 className="text-base font-bold">{c.listTitle}</h2>
            <p className="text-xs text-muted">{c.listBody}</p>
          </div>
          {access.edit ? (
            <button type="button" className={cls.btnPrimary} onClick={() => (setNotice(null), setCreating(true))}>
              <Plus size={16} aria-hidden />
              {c.newRule}
            </button>
          ) : null}
        </div>
        {sorted.length ? (
          <div className="overflow-x-auto rounded-control border border-line">
            <table className="w-full text-left text-[13px]">
              <thead className="bg-canvas text-xs text-muted">
                <tr>
                  {[c.scope, p.approvals.status, c.rate, p.distance.applies, p.approvals.action].map((h) => (
                    <th key={h} scope="col" className="px-3.5 py-2.5 font-medium">
                      {h}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {sorted.map((r) => (
                  <tr key={r.id} className="border-t border-line">
                    <th scope="row" className="px-3.5 py-2.5 font-semibold">
                      {scopeName(r, routes)}
                      <span className="block text-xs font-normal text-muted">{p.version(r.version)}</span>
                    </th>
                    <td className="px-3.5 py-2.5">
                      <PhaseBadge rule={r} now={now} />
                    </td>
                    <td className="px-3.5 py-2.5 font-semibold tabular-nums">{rateText(r)}</td>
                    <td className="px-3.5 py-2.5">{whenText(r, now)}</td>
                    <td className="px-3.5 py-2.5">
                      {isOpen(r) ? (
                        <button type="button" className={cls.btnSecondary} onClick={() => show(r.id)}>
                          {r.status === "DRAFT" && access.edit ? p.approvals.edit : r.status === "PENDING_APPROVAL" && access.approve ? p.approvals.review : p.approvals.open}
                        </button>
                      ) : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <EmptyState message={c.none} />
        )}
      </Card>

      {opened && (opened.status !== "DRAFT" || !access.edit) ? (
        <ReviewDialog
          kind="commission-rules"
          rule={opened}
          baseline={baseline}
          following={nextAfter(opened, scope, now)}
          title={c.dialog(scopeName(opened, routes), opened.version)}
          rows={rows(baseline, opened)}
          seen={commissionRuleStamp(opened, scope, now)}
          now={now}
          access={access}
          onClose={close}
          onNotice={setNotice}
        />
      ) : null}
      {creating || (opened?.status === "DRAFT" && access.edit) ? (
        <Editor key={creating ? "new" : opened!.id} rule={creating ? undefined : opened} rules={rules} routes={routes} now={now} onSaved={saved} onClose={close} onOpen={show} />
      ) : null}
    </div>
  );
}

function Editor({
  rule,
  rules,
  routes,
  now,
  onSaved,
  onClose,
  onOpen,
}: {
  rule: CommissionRule | undefined;
  rules: CommissionRule[];
  routes: RouteOption[];
  now: number;
  onSaved: (n: Notice) => void;
  onClose: () => void;
  onOpen: (id: string) => void;
}) {
  const [scopeType, setScopeType] = useState<CommissionScope>(rule?.scopeType ?? "GLOBAL");
  const [ref, setRef] = useState(rule?.scopeRef ?? "");
  const [percent, setPercent] = useState(rule ? inputMinor(rule.rateBps) : "");
  const [fixed, setFixed] = useState(fixedOf(rule) ? inputMinor(fixedOf(rule)) : "");
  const [start, setStart] = useState(() => startFrom(rule, now));
  const [note, setNote] = useState(rule?.changeNote ?? "");
  const [checked, setChecked] = useState(false);
  const [server, setServer] = useState<Record<string, string>>({});

  const scope = { scopeType, scopeRef: scopeType === "GLOBAL" ? undefined : ref || undefined };
  const sameScope = rules.filter((r) => sameCommissionScope(r, scope));
  const blocking = rule ? undefined : sameScope.find(isOpen);
  const live = inEffectAt(sameScope, now);
  // A percentage with two decimals is a whole number of basis points: "12.5" → 1250.
  const rateBps = parseHundredths(percent);
  const fixedMinor = fixed.trim() ? parseHundredths(fixed) : 0;
  const errors = {
    scopeRef: scopeType !== "GLOBAL" && !ref ? p.errors.scope : undefined,
    rateBps: rateBps === null || rateBps > 10_000 ? p.errors.percent : undefined,
    fixed: amountError(fixedMinor),
  };
  const cut = errors.rateBps || errors.fixed ? null : commissionOn(SAMPLE_FARE, rateBps!, fixedMinor!);

  function check(): boolean {
    setChecked(true);
    const late = startIso(start) === null;
    setServer(late ? { effectiveFrom: p.errors.futureStart } : {});
    return !errors.scopeRef && !errors.rateBps && !errors.fixed && !late && !blocking;
  }

  async function send(submit: boolean): Promise<SaveResult> {
    const res = await saveCommissionRuleAction(
      rule?.id ?? null,
      { ...scope, rateBps: rateBps!, fixed: fixedMinor ? birr(fixedMinor) : undefined, effectiveFrom: startIso(start) ?? undefined, changeNote: note },
      submit,
    );
    if (!res.ok) setServer(res.fieldErrors ?? {});
    return res;
  }

  const refError = (checked ? errors.scopeRef : undefined) ?? server.scopeRef;
  return (
    <Modal open onClose={onClose} labelledBy="commission-editor-title" className={DIALOG}>
      <div className="flex flex-col gap-4">
        <div className="flex flex-col gap-1">
          <h2 id="commission-editor-title" className="text-base font-bold">
            {rule ? c.dialog(scopeName(rule, routes), rule.version) : c.dialogNew}
          </h2>
          <p className="text-[13px] text-muted">
            {live ? `${p.version(live.version)} ${p.phase.LIVE.toLowerCase()}: ${rateText(live)}. ` : ""}
            {p.form.notCharged}
          </p>
        </div>
        {rule?.returnReason ? (
          <TitledBanner tone="danger" title={p.review.returnedTitle(rule.returnReason)}>
            {p.review.returnedBody}
          </TitledBanner>
        ) : null}
        <div className="grid items-start gap-3 sm:grid-cols-2">
          <Field id="cr-scope" label={c.scope} error={server.scopeType}>
            {/* The scope of an existing draft stays: a version belongs to its scope. */}
            <select
              id="cr-scope"
              value={scopeType}
              disabled={!!rule}
              onChange={(e) => {
                setScopeType(e.target.value as CommissionScope);
                setRef("");
              }}
              className={cls.input}
            >
              {(Object.keys(c.scopes) as CommissionScope[]).map((s) => (
                <option key={s} value={s}>
                  {c.scopes[s]}
                </option>
              ))}
            </select>
          </Field>
          {scopeType === "GLOBAL" ? null : (
            <Field id="cr-ref" label={scopeType === "ROUTE" ? c.route : c.category} error={refError}>
              <select id="cr-ref" value={ref} disabled={!!rule} onChange={(e) => setRef(e.target.value)} aria-invalid={!!refError || undefined} className={cls.input}>
                <option value="">{scopeType === "ROUTE" ? c.chooseRoute : c.category}</option>
                {scopeType === "ROUTE"
                  ? routes.map((r) => (
                      <option key={r.id} value={r.id}>
                        {r.code} · {r.nameEn}
                      </option>
                    ))
                  : CATEGORY_CODES.map((code) => (
                      <option key={code} value={code}>
                        {categoryLabel(code)}
                      </option>
                    ))}
              </select>
            </Field>
          )}
        </div>
        {blocking ? (
          <TitledBanner tone="warning" title={c.openExists(blocking.version)}>
            <button type="button" className="font-semibold text-teal hover:text-teal-dark" onClick={() => onOpen(blocking.id)}>
              {c.openIt}
            </button>
          </TitledBanner>
        ) : null}
        <div className="grid items-start gap-3 sm:grid-cols-2">
          <AmountField id="cr-percent" label={c.percent} value={percent} onChange={(v) => (setPercent(v), setServer({}))} hint={c.percentHint} error={(checked || percent.trim() ? errors.rateBps : undefined) ?? server.rateBps} />
          <AmountField id="cr-fixed" label={c.fixed} value={fixed} onChange={(v) => (setFixed(v), setServer({}))} hint={c.fixedHint} error={errors.fixed ?? server.fixed} />
        </div>
        {cut !== null ? (
          <p className="rounded-control bg-canvas px-3 py-2.5 text-[13px]" data-testid="commission-example">
            {c.exampleText(formatBirr(SAMPLE_FARE), formatBirr(cut), formatBirr(SAMPLE_FARE - cut))}
          </p>
        ) : null}
        <div className="grid items-start gap-3 sm:grid-cols-2">
          <StartField id="cr-start" value={start} onChange={(s) => (setStart(s), setServer({}))} error={server.effectiveFrom} />
          <NoteField id="cr-note" value={note} onChange={setNote} />
        </div>
        <EditorActions name={rule ? p.version(rule.version).toLowerCase() : c.newRule.toLowerCase()} check={check} send={send} onSaved={onSaved} onCancel={onClose} />
      </div>
    </Modal>
  );
}
