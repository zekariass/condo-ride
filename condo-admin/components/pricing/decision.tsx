"use client";

import { Check, Undo2 } from "lucide-react";
import { useState } from "react";

import { cls } from "@/components/ui";
import { ActionDialog } from "@/components/verification/action-dialog";
import { approvePricingAction, returnPricingAction } from "@/lib/actions/pricing";
import type { PricingKind } from "@/lib/admin-api";
import type { RuleBase } from "@/lib/api-types-m3a";
import { formatAddisDateTime } from "@/lib/format";
import { isOwn, startsOnApproval } from "@/lib/pricing";
import type { PricingAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

import { TitledBanner, type Notice } from "./parts";

const r = t.pricing.review;

/**
 * Under the comparison of a submitted change: approve or return for a Finance approver, never for their own change.
 * `seen` is the stamp of what is on screen (lib/pricing.ts); the action refuses when it is out of date.
 */
export function Decision({
  kind,
  rule,
  replaces,
  next,
  seen,
  now,
  access,
  onDone,
}: {
  kind: PricingKind;
  rule: RuleBase;
  replaces: RuleBase | undefined;
  /** Already approved for a later start: this change ends there. */
  next: RuleBase | undefined;
  seen: string;
  now: number;
  access: PricingAccess;
  onDone: (notice: Notice, decided: boolean) => void;
}) {
  const [dialog, setDialog] = useState<"approve" | "return" | null>(null);
  if (rule.status !== "PENDING_APPROVAL") return null;
  if (!access.approve)
    return (
      <TitledBanner tone="info" title={r.waiting}>
        {r.waitingBody}
      </TitledBanner>
    );
  if (isOwn(rule, access.staffId))
    return (
      <TitledBanner tone="warning" title={rule.submittedById === access.staffId ? r.ownSubmitted : r.ownCreated}>
        {r.ownBody}
      </TitledBanner>
    );

  const close = () => setDialog(null);
  return (
    <div className="flex flex-wrap gap-2">
      <button type="button" className={cls.btnPrimary} onClick={() => setDialog("approve")}>
        <Check size={16} aria-hidden />
        {r.approve(rule.version)}
      </button>
      <button type="button" className={`${cls.btnDanger} h-10 text-[13px]`} onClick={() => setDialog("return")}>
        <Undo2 size={16} aria-hidden />
        {r.returnIt}
      </button>
      <ActionDialog
        open={dialog === "approve"}
        onClose={close}
        id="approve-pricing"
        title={r.approveTitle(rule.version)}
        icon={<Check size={18} aria-hidden />}
        body={[
          startsOnApproval(rule, now) ? r.approveNow : r.approveLater(formatAddisDateTime(rule.effectiveFrom)),
          replaces ? r.replaces(replaces.version) : null,
          next ? r.runsUntil(next.version, formatAddisDateTime(next.effectiveFrom)) : null,
          r.booked,
        ]
          .filter(Boolean)
          .join(" ")}
        confirmLabel={r.approve(rule.version)}
        onConfirm={async () => {
          const res = await approvePricingAction(kind, rule.id, seen);
          if (res.ok) onDone({ tone: "success", text: r.approved(rule.version) }, true);
          else if (res.code === "CHANGED") {
            // Close the dialog: confirming again would approve content nobody has looked at yet.
            onDone({ tone: "danger", text: res.message }, false);
            return { ok: true };
          }
          return res;
        }}
      />
      <ActionDialog
        open={dialog === "return"}
        onClose={close}
        id="return-pricing"
        title={r.returnTitle(rule.version)}
        icon={<Undo2 size={18} aria-hidden />}
        tone="danger"
        confirmLabel={r.returnIt}
        text={{ field: "reason", label: r.reason, hint: r.reasonHint, maxLength: 500 }}
        onConfirm={async ({ text }) => {
          const res = await returnPricingAction(kind, rule.id, text);
          if (res.ok) onDone({ tone: "success", text: r.returnedDone(rule.version) }, true);
          return res;
        }}
      />
    </div>
  );
}
