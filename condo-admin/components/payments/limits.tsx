"use client";

import { Clock } from "lucide-react";
import Link from "next/link";
import { useState } from "react";

import { NoticeBanner, type Notice } from "@/components/pricing/parts";
import { Banner, Card } from "@/components/ui";
import { ActionButton } from "@/components/verification/action-button";
import type { CashLimits } from "@/lib/api-types-m4";
import { formatAddisDate } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { statusNow } from "@/lib/payments";
import type { PaymentAccess } from "@/lib/roles";
import { t } from "@/lib/strings";

import { ApprovalDialog } from "./approval-dialog";
import { SectionTitle, wideSecondary } from "./parts";
import { LimitsDialog } from "./request-dialogs";
import { describe } from "./text";

const l = t.payments.limits;

/** A08c · The limits that stop new cash bookings (Figma 83:1046). */
export function Limits({ limits, now, access }: { limits: CashLimits; now: number; access: PaymentAccess }) {
  const [dialog, setDialog] = useState<"change" | "review" | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const pending = limits.pending && statusNow(limits.pending, now) === "PENDING" ? limits.pending : undefined;
  const own = limits.driversWithOwnLimits;
  const open = (next: typeof dialog) => {
    setNotice(null);
    setDialog(next);
  };
  return (
    <div className="flex flex-col gap-4">
      <NoticeBanner notice={notice} />
      <Card className="flex flex-col items-start gap-4 p-4.5">
        <SectionTitle title={l.title} body={l.body} />
        <dl className="flex flex-wrap gap-x-10 gap-y-3">
          {[
            [l.rides, String(limits.maxRides)],
            [l.amount, formatBirr(limits.maxAmount.amountMinor)],
            [l.warning, l.percent(limits.warningAtPercent)],
            [l.since, limits.since ? formatAddisDate(limits.since) : l.fromStart],
          ].map(([label, value]) => (
            <div key={label} className="flex flex-col gap-0.5">
              <dt className="text-xs text-muted">{label}</dt>
              <dd className="text-lg leading-tight font-bold tabular-nums">{value}</dd>
            </div>
          ))}
        </dl>
        {pending ? (
          <Banner tone="info">
            <Clock size={18} className="mt-px shrink-0" aria-hidden />
            <span>
              {l.pending(describe(pending).sub)}{" "}
              <button type="button" onClick={() => open("review")} className="font-semibold underline focus-visible:outline-2 focus-visible:outline-teal">
                {access.approve && !pending.mine ? t.payments.approvals.review : t.payments.approvals.open}
              </button>
            </span>
          </Banner>
        ) : null}
        <ActionButton primary icon={null} label={l.change} allowed={access.request && !pending} needs={access.request ? t.payments.driver.waiting : access.needsRequest} onClick={() => open("change")} />
      </Card>
      <Card className="flex flex-col items-start gap-4 p-4.5">
        <SectionTitle title={l.ownTitle} body={own ? l.ownBody(own) : l.ownNone} />
        <Link href={own ? "/payments?status=OWN_LIMITS" : "/payments?status=ALL"} className={wideSecondary}>
          {own ? l.show : l.showAll}
        </Link>
      </Card>
      {dialog === "change" ? (
        <LimitsDialog
          current={{ maxRides: limits.maxRides, maxAmountMinor: limits.maxAmount.amountMinor }}
          onClose={() => setDialog(null)}
          onSent={() => {
            setDialog(null);
            setNotice({ tone: "success", text: t.payments.form.sent });
          }}
        />
      ) : null}
      {dialog === "review" && pending ? <ApprovalDialog approval={pending} access={access} now={now} onClose={() => setDialog(null)} onNotice={setNotice} /> : null}
    </div>
  );
}
