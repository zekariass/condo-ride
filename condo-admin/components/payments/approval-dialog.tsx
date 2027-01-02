"use client";

import { AlertTriangle, FileText, Gift, Undo2, X } from "lucide-react";
import Link from "next/link";
import { useEffect, useState, type ReactNode } from "react";

import { Modal } from "@/components/modal";
import { TitledBanner, type Notice } from "@/components/pricing/parts";
import { Banner, cls } from "@/components/ui";
import { ActionDialog, problemText } from "@/components/verification/action-dialog";
import { Pill } from "@/components/verification/badges";
import { approveAction, rejectAction, standingAction, withdrawAction } from "@/lib/actions/payments";
import type { Approval, CashPosition } from "@/lib/api-types-m4";
import { formatAddisDate, formatAddisDateTime, formatDay } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { afterPayment, statusNow } from "@/lib/payments";
import type { PaymentAccess } from "@/lib/roles";
import { APPROVAL_STATUS_LABEL, t } from "@/lib/strings";

import { ErrorBanner, Facts, wideSecondary } from "./parts";
import { ReceiptViewer } from "./receipt-viewer";
import { APPROVAL_TONE, isGeneral, methodName, takenBack } from "./text";
import { useAttempt, useSubmission } from "./use-submission";

const r = t.payments.review;

/** After these, what is on screen is out of date: nothing more is decided from it. */
const OUT_OF_DATE = ["INVALID_STATE", "PRECONDITION_FAILED", "NOT_FOUND"];
/** From approveAction: the request still waits, but approving it cannot work any more. */
const IMPOSSIBLE = "CHANGE_IMPOSSIBLE";

type Standing = { position: CashPosition; open: number[] };

/** 84:137 · One request with everything the decision depends on. Also shows decided ones, without buttons. */
export function ApprovalDialog({ approval: a, access, now, onClose, onNotice }: { approval: Approval; access: PaymentAccess; now: number; onClose: () => void; onNotice: (n: Notice) => void }) {
  const status = statusNow(a, now);
  const waiting = status === "PENDING";
  const [dialog, setDialog] = useState<"reject" | "withdraw" | "receipt" | null>(null);
  const { submit, pending, error } = useSubmission();
  const attempt = useAttempt();
  const standing = useStanding(a, waiting);

  const outOfDate = !!error && OUT_OF_DATE.includes(error.code);
  const impossible = error?.code === IMPOSSIBLE;
  const decide = waiting && access.approve && !a.mine && !outOfDate;
  const done = (text: string) => {
    onNotice({ tone: "success", text });
    onClose();
  };
  const { amount, evidenceUrlAvailable, programmeId } = a.details;
  const title = a.type === "MANUAL_SETTLEMENT" ? r.title.MANUAL_SETTLEMENT(methodName(a)) : a.type === "CASH_OVERRIDE" && !a.details.until ? r.endOverride : r.title[a.type];
  const asked = formatAddisDateTime(a.requestedAt);
  /** A transfer, in or out. */
  const hasReceipt = a.type === "MANUAL_SETTLEMENT" || a.type === "REFUND_SENT";

  return (
    <Modal open onClose={onClose} labelledBy="approval-title">
      <div className="flex flex-col gap-4">
        <div className="flex flex-col gap-2">
          <div className="flex items-start gap-2">
            <h2 id="approval-title" className="flex-1 text-base font-bold">
              {title}
            </h2>
            {waiting ? null : (
              <Pill tone={APPROVAL_TONE[status]} dot={false}>
                {APPROVAL_STATUS_LABEL[status]}
              </Pill>
            )}
          </div>
          <p className="text-[13px] text-muted">{a.mine ? r.askedByYou(asked) : r.askedBy(a.requestedBy.name, asked)}</p>
        </div>

        <Facts rows={[...facts(a, waiting, standing.data), ...closing(a, status === "PENDING")]} />
        {standing.failed ? <p className="text-xs text-muted">{r.loadFailed}</p> : null}

        {hasReceipt ? (
          evidenceUrlAvailable ? (
            <button type="button" onClick={() => setDialog("receipt")} className={`${wideSecondary} w-full justify-start px-3.5`}>
              <FileText size={16} aria-hidden />
              {r.openReceipt}
            </button>
          ) : (
            <p className="text-xs text-muted">{r.noReceipt}</p>
          )
        ) : null}
        {programmeId ? (
          <Link href={`/rewards/${encodeURIComponent(programmeId)}`} className={`${wideSecondary} w-full justify-start px-3.5`}>
            <Gift size={16} aria-hidden />
            {r.openProgramme}
          </Link>
        ) : null}

        {error ? <ErrorBanner>{impossible ? `${problemText(error)} ${r.impossible}` : outOfDate && error.code !== "PRECONDITION_FAILED" ? `${problemText(error)} ${r.reload}` : problemText(error)}</ErrorBanner> : null}
        {status === "EXPIRED" && a.status === "PENDING" ? <p className="text-[13px] text-muted">{r.expired}</p> : null}
        {decide && !impossible ? (
          <Banner tone="warning">
            <AlertTriangle size={18} className="mt-px shrink-0" aria-hidden />
            <span>{a.type === "MANUAL_SETTLEMENT" ? r.checkMoney : a.type === "REFUND_SENT" ? r.checkRefund : a.type === "REWARD_START" ? r.checkProgramme : r.checkReason}</span>
          </Banner>
        ) : waiting && a.mine ? (
          <TitledBanner tone="info" title={r.ownTitle}>
            {r.ownBody}
          </TitledBanner>
        ) : waiting && !access.approve ? (
          <TitledBanner tone="info" title={r.waitingTitle}>
            {r.waitingBody}
          </TitledBanner>
        ) : null}

        <div className="flex flex-wrap justify-end gap-2">
          <button type="button" onClick={onClose} className={wideSecondary}>
            {r.close}
          </button>
          {waiting && a.mine && !outOfDate ? (
            <button type="button" onClick={() => setDialog("withdraw")} className={wideSecondary}>
              {r.withdraw}
            </button>
          ) : null}
          {decide ? (
            <>
              <button type="button" disabled={pending} onClick={() => setDialog("reject")} className={`${cls.btnDanger} h-10 text-[13px]`}>
                {r.reject}
              </button>
              {impossible ? null : (
                <button type="button" disabled={pending} onClick={() => submit(a.version, (key) => approveAction(a.id, a.version, key), () => done(r.approved))} className={cls.btnPrimary}>
                  {pending ? r.approving : r.approve}
                </button>
              )}
            </>
          ) : null}
        </div>
      </div>

      {amount && hasReceipt ? <ReceiptViewer approval={a} open={dialog === "receipt"} onClose={() => setDialog(null)} /> : null}
      <ActionDialog
        open={dialog === "reject"}
        onClose={() => setDialog(null)}
        id="reject-request"
        title={r.rejectTitle}
        body={r.rejectBody}
        icon={<X size={18} aria-hidden />}
        tone="danger"
        confirmLabel={r.rejectConfirm}
        text={{ field: "reason", label: t.payments.form.reason, maxLength: 500 }}
        onConfirm={async ({ text }) => {
          const res = await attempt(["reject", text], (key) => rejectAction(a.id, a.version, text, key));
          if (res.ok) done(r.rejected);
          return res;
        }}
      />
      <WithdrawDialog approval={a} open={dialog === "withdraw"} onClose={() => setDialog(null)} onDone={() => done(r.withdrawn)} />
    </Modal>
  );
}

export function WithdrawDialog({ approval, open, onClose, onDone }: { approval: Approval; open: boolean; onClose: () => void; onDone: () => void }) {
  const attempt = useAttempt();
  return (
    <ActionDialog
      open={open}
      onClose={onClose}
      id="withdraw-request"
      title={r.withdrawTitle}
      body={r.withdrawBody}
      icon={<Undo2 size={18} aria-hidden />}
      confirmLabel={r.withdraw}
      onConfirm={async () => {
        const res = await attempt(["withdraw", approval.id, approval.version], (key) => withdrawAction(approval.id, approval.version, key));
        if (res.ok) onDone();
        return res;
      }}
    />
  );
}

/** What the driver owes at this moment: it may have changed since somebody asked. */
function useStanding(a: Approval, waiting: boolean): { data: Standing | null; failed: boolean } {
  const [data, setData] = useState<Standing | null>(null);
  const [failed, setFailed] = useState(false);
  const driverId = waiting && a.type === "MANUAL_SETTLEMENT" ? a.target.id : null;
  useEffect(() => {
    if (!driverId) return;
    let live = true;
    standingAction(driverId).then(
      (res) => {
        if (!live) return;
        if (res.ok) setData(res.data);
        else setFailed(true);
      },
      () => live && setFailed(true),
    );
    return () => {
      live = false;
    };
  }, [driverId]);
  return { data, failed };
}

function facts(a: Approval, waiting: boolean, now: Standing | null): [string, ReactNode][] {
  const d = a.details;
  const money = (m: { amountMinor: number } | null | undefined) => (m ? formatBirr(m.amountMinor) : "—");
  const driver: [string, ReactNode] = [r.driver, now ? `${a.target.label} · ${now.position.driver.phoneMasked}` : a.target.label];
  switch (a.type) {
    case "MANUAL_SETTLEMENT": {
      const rows: [string, ReactNode][] = [driver, [r.amount, money(d.amount)], [r.reference, <span key="ref" className="break-all">{d.reference ?? "—"}</span>], [r.paidOn, d.paidOn ? formatDay(d.paidOn) : "—"]];
      if (!waiting || !now || !d.amount) return [...rows, [waiting ? r.owedNow : r.owedThen, waiting && !now ? "…" : money(d.outstanding)]];
      const { position, open } = now;
      const after = afterPayment({ ...position, outstanding: position.outstanding.amountMinor, maxOutstanding: position.maxOutstanding.amountMinor }, open, d.amount.amountMinor);
      const cash = after.cash === "again" ? r.cashAgain : after.cash === "paused" ? r.cashPaused : null;
      return [
        ...rows,
        [r.owedNow, money(position.outstanding)],
        [r.owedAfter, [formatBirr(after.owed), after.prepaid ? r.toPrepaid(formatBirr(after.prepaid)) : null, cash].filter(Boolean).join(" · ")],
      ];
    }
    case "LIABILITY_REVERSAL":
    case "LIABILITY_WRITE_OFF": {
      const paid = d.amount && d.outstanding ? d.amount.amountMinor - d.outstanding.amountMinor : 0;
      return [
        driver,
        [r.trip, d.routeCode ?? "—"],
        [r.commission, money(d.amount)],
        [r.stillOwed, money(d.outstanding)],
        ...(a.type === "LIABILITY_REVERSAL" && paid > 0 ? ([[r.paidBack, formatBirr(paid)]] as [string, ReactNode][]) : []),
      ];
    }
    case "CASH_OVERRIDE":
      return [
        driver,
        d.until ? [r.until, formatAddisDate(d.until)] : [r.ends, r.endsNow],
        [r.owedThen, money(d.outstanding)],
        ...(d.currentMaxRides && d.currentMaxAmount ? ([[r.limits, t.payments.limitPair(d.currentMaxRides, money(d.currentMaxAmount))]] as [string, ReactNode][]) : []),
      ];
    case "CASH_LIMITS": {
      const who: [string, ReactNode] = isGeneral(a) ? [r.appliesTo, r.everybody] : driver;
      if (!d.maxRides || !d.maxAmount) return [who, [r.newLimits, r.general]];
      return [
        who,
        [r.ridesLimit, d.currentMaxRides ? r.change(String(d.currentMaxRides), String(d.maxRides)) : d.maxRides],
        [r.amountLimit, d.currentMaxAmount ? r.change(money(d.currentMaxAmount), money(d.maxAmount)) : money(d.maxAmount)],
      ];
    }
    case "REFUND_SENT":
      return [
        [r.passenger, a.target.label],
        [r.booking, d.bookingCode ?? "—"],
        [r.amount, money(d.amount)],
        [r.sentHow, methodName(a)],
        [r.reference, <span key="ref" className="break-all">{d.reference ?? "—"}</span>],
        [r.sentOn, d.paidOn ? formatDay(d.paidOn) : "—"],
      ];
    case "REWARD_START":
      return [[r.programme, a.target.label], ...kindOf(d), [r.budget, money(d.amount)]];
    case "REWARD_BUDGET":
      return [[r.programme, a.target.label], ...kindOf(d), [r.budget, r.change(money(d.previousAmount), money(d.amount))]];
    case "REWARD_REVERSAL":
      return [[r.person, a.target.label], ...kindOf(d), [r.amount, takenBack(a)]];
  }
}

const kindOf = ({ programmeKind }: Approval["details"]): [string, ReactNode][] => (programmeKind ? [[r.programmeKind, t.rewards.kind[programmeKind]]] : []);

/** The reason, and how it ended or until when it waits. */
function closing(a: Approval, waiting: boolean): [string, ReactNode][] {
  const rows: [string, ReactNode][] = [];
  if (a.reason) rows.push([a.type === "MANUAL_SETTLEMENT" ? r.note : r.reason, <span key="why" className="font-normal">{a.reason}</span>]);
  if (waiting) rows.push([r.expires, formatAddisDate(a.expiresAt)]);
  if (a.decidedBy && a.decidedAt) rows.push([r.decidedBy, r.decidedAt(a.decidedBy.name, formatAddisDateTime(a.decidedAt))]);
  if (a.decisionReason) rows.push([r.whyRejected, <span key="no" className="font-normal">{a.decisionReason}</span>]);
  return rows;
}
