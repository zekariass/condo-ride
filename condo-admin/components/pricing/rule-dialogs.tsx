"use client";

import { useState, type ReactNode } from "react";

import { Modal } from "@/components/modal";
import { cls } from "@/components/ui";
import { ActionDialog, problemText } from "@/components/verification/action-dialog";
import type { SaveResult } from "@/lib/actions/pricing";
import type { PricingKind } from "@/lib/admin-api";
import type { RuleBase } from "@/lib/api-types-m3a";
import { formatAddisDateTime } from "@/lib/format";
import { phaseOf } from "@/lib/pricing";
import type { PricingAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

import { Decision } from "./decision";
import { NoticeBanner, PhaseBadge, TitledBanner, type Notice } from "./parts";
import { whenText } from "./text";

const p = t.pricing;
const r = p.review;

export const DIALOG = "w-[min(42rem,calc(100vw-2rem))] p-6";

export type CompareRow = { label: string; now: ReactNode; next: ReactNode; diff: ReactNode; same: boolean };

export function CompareTable({ caption, rows }: { caption: string; rows: CompareRow[] }) {
  return (
    <div className="overflow-x-auto rounded-control border border-line">
      <table className="w-full text-left text-[13px] tabular-nums" data-testid="rule-diff">
        <thead className="bg-canvas text-xs text-muted">
          <tr>
            {[caption, r.live, r.next, r.difference].map((h) => (
              <th key={h} scope="col" className="px-3.5 py-2.5 font-medium">
                {h}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((x) => (
            <tr key={x.label} className="border-t border-line">
              <th scope="row" className="px-3.5 py-2.5 font-semibold">
                {x.label}
              </th>
              <td className="px-3.5 py-2.5">{x.now}</td>
              <td className="px-3.5 py-2.5">{x.next}</td>
              <td className="px-3.5 py-2.5">{x.diff}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** Review of one distance or commission rule against the version it replaces, with the decision buttons. */
export function ReviewDialog({
  kind,
  rule,
  baseline,
  following,
  title,
  rows,
  seen,
  now,
  access,
  onClose,
  onNotice,
}: {
  kind: PricingKind;
  rule: RuleBase;
  baseline: RuleBase | undefined;
  following: RuleBase | undefined;
  title: string;
  rows: CompareRow[];
  seen: string;
  now: number;
  access: PricingAccess;
  onClose: () => void;
  onNotice: (n: Notice) => void;
}) {
  const [notice, setNotice] = useState<Notice | null>(null);
  const changed = baseline ? rows.filter((x) => !x.same) : rows;
  const same = baseline ? rows.filter((x) => x.same).map((x) => x.label.toLowerCase()) : [];
  const who = rule.submittedByName ? r.submittedBy(rule.submittedByName) : rule.createdByName ? r.createdBy(rule.createdByName) : null;
  return (
    <Modal open onClose={onClose} labelledBy="rule-review-title" className={DIALOG}>
      <div className="flex flex-col gap-4">
        <div className="flex flex-col gap-1">
          <div className="flex flex-wrap items-center gap-2">
            <h2 id="rule-review-title" className="text-base font-bold">
              {title}
            </h2>
            <PhaseBadge rule={rule} now={now} />
          </div>
          <p className="text-xs text-muted">{[who, rule.changeNote ? `“${rule.changeNote}”` : null, whenText(rule, now)].filter(Boolean).join(" · ")}</p>
        </div>
        {rule.status === "DRAFT" && rule.returnReason ? (
          <TitledBanner tone="danger" title={r.returnedTitle(rule.returnReason)}>
            {r.returnedBody}
          </TitledBanner>
        ) : null}
        {changed.length ? (
          <CompareTable
            caption={baseline ? r.title(`${p.version(baseline.version).toLowerCase()} (${p.phase[phaseOf(baseline, now)].toLowerCase()})`) : r.titleFirst}
            rows={changed}
          />
        ) : (
          <p className="text-[13px]">{r.noChange}</p>
        )}
        <p className="text-xs text-muted">{[same.length ? r.unchanged(same.join(", ")) : null, following ? r.runsUntil(following.version, formatAddisDateTime(following.effectiveFrom)) : null, r.booked].filter(Boolean).join(" ")}</p>
        <NoticeBanner notice={notice} />
        <Decision
          kind={kind}
          rule={rule}
          replaces={baseline}
          next={following}
          seen={seen}
          now={now}
          access={access}
          onDone={(n, decided) => {
            if (!decided) return setNotice(n);
            onNotice(n);
            onClose();
          }}
        />
        <div className="flex justify-end">
          <button type="button" onClick={onClose} className={`${cls.btnSecondary} h-10 text-[13px]`}>
            {r.close}
          </button>
        </div>
      </div>
    </Modal>
  );
}

/** Save and submit buttons of a rule editor. `check` validates and shows its own field errors. */
export function EditorActions({
  name,
  check,
  send,
  onSaved,
  onCancel,
}: {
  name: string;
  check: () => boolean;
  send: (submit: boolean) => Promise<SaveResult>;
  onSaved: (n: Notice) => void;
  onCancel: () => void;
}) {
  const [confirming, setConfirming] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function run(submit: boolean): Promise<SaveResult> {
    setSaving(true);
    setError(null);
    const res = await send(submit);
    setSaving(false);
    if (!res.ok) setError(problemText(res));
    else if (res.submitError) onSaved({ tone: "danger", text: p.form.savedNotSubmitted(problemText(res.submitError)) });
    else onSaved({ tone: "success", text: submit ? p.form.submitted : p.form.saved });
    return res;
  }

  return (
    <>
      <NoticeBanner notice={error ? { tone: "danger", text: error } : null} />
      <div className="flex flex-wrap gap-2">
        <button type="button" className={cls.btnPrimary} disabled={saving} onClick={() => check() && setConfirming(true)}>
          {p.form.submit}
        </button>
        <button type="button" className={`${cls.btnSecondary} h-10 text-[13px]`} disabled={saving} onClick={() => void (check() && run(false))}>
          {saving ? t.common.saving : p.form.save}
        </button>
        <button type="button" className={`${cls.btnSecondary} h-10 text-[13px]`} disabled={saving} onClick={onCancel}>
          {t.common.cancel}
        </button>
      </div>
      <ActionDialog
        open={confirming}
        onClose={() => setConfirming(false)}
        id="submit-rule"
        title={p.form.confirmTitle(name)}
        body={p.form.confirmBody}
        confirmLabel={p.form.submit}
        onConfirm={() => run(true)}
      />
    </>
  );
}
