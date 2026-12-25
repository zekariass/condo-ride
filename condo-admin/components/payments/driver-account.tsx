"use client";

import Link from "next/link";
import { useState } from "react";

import { NoticeBanner, type Notice } from "@/components/pricing/parts";
import { RoleNote } from "@/components/role-gate";
import { Card, cls, EmptyState, ErrorState } from "@/components/ui";
import { ActionButton } from "@/components/verification/action-button";
import { Pill } from "@/components/verification/badges";
import { LoadMore, StatusTabs, usePaged } from "@/components/verification/list-parts";
import { listLiabilitiesAction, listTransactionsAction } from "@/lib/actions/payments";
import type { Approval, ApprovalType, DriverPosition, Liability, LiabilityFilter, Page, Transaction } from "@/lib/api-types-m4";
import { formatAddisDateTime, formatAddisDayMonth } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { statusNow } from "@/lib/payments";
import type { PaymentAccess } from "@/lib/roles";
import { CASH_STATE_LABEL, codeText, LIABILITY_STATUS_LABEL, historyReason, t, TRANSACTION_LABEL } from "@/lib/strings";

import { ApprovalDialog, WithdrawDialog } from "./approval-dialog";
import { CardGrid, cell, SectionTitle, StatCard, Table, TwoLines } from "./parts";
import { CorrectionDialog, EndOverrideDialog, LimitsDialog, OverrideDialog, PaymentDialog } from "./request-dialogs";
import { describe, expiresText, personName } from "./text";

const d = t.payments.driver;

type List<T> = { page: Page<T> | null; error: string | null };
type Dialog = { kind: "pay" | "allow" | "endOverride" | "limits" } | { kind: "correct"; trip: Liability } | { kind: "review" | "withdraw"; approval: Approval };

/** A08a · What one driver owes, what waits for approval, and the requests a finance officer can make (Figma 83:414). */
export function DriverAccount({
  position,
  filter,
  trips,
  transactions,
  now,
  access,
}: {
  position: DriverPosition;
  filter: LiabilityFilter;
  trips: List<Liability>;
  transactions: List<Transaction>;
  now: number;
  access: PaymentAccess;
}) {
  const { driver, state } = position;
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const open = (next: Dialog) => {
    setNotice(null);
    setDialog(next);
  };
  const close = () => setDialog(null);
  const sent = () => {
    close();
    setNotice({ tone: "success", text: t.payments.form.sent });
  };

  const pending = position.pending ?? [];
  const live = pending.filter((x) => statusNow(x, now) === "PENDING");
  const waits = (type: ApprovalType) => live.some((x) => x.type === type);
  const button = (type: ApprovalType) => ({ allowed: access.request && !waits(type), needs: access.request ? d.waiting : access.needsRequest });
  const tone = state === "RESTRICTED" ? "danger" : state === "NEAR_LIMIT" ? "warning" : "plain";
  // Newest first: when the present pause began.
  const paused = position.history.findIndex((h) => h.eligible);
  const since = state === "RESTRICTED" ? position.history[(paused < 0 ? position.history.length : paused) - 1]?.at : undefined;
  const cashSub = {
    RESTRICTED: since ? d.since(formatAddisDateTime(since)) : t.payments.cards.pausedSub,
    OVERRIDE: d.whateverOwed,
    NEAR_LIMIT: d.closeToLimit,
    OK: d.underLimits,
  }[state];

  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{driver.name}</h1>
        <nav aria-label={d.crumbs} className="flex flex-wrap gap-x-2 text-[13px] text-muted">
          <Link href="/payments" className="hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
            {t.payments.title}
          </Link>
          <span aria-hidden>›</span>
          <Link href="/payments" className="hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
            {t.payments.tabs.balances}
          </Link>
          <span aria-hidden>›</span>
          <span aria-current="page">
            {driver.name} · <span className="whitespace-nowrap">{driver.phoneMasked}</span>
          </span>
        </nav>
      </header>

      <CardGrid>
        <StatCard label={d.owed} value={formatBirr(position.outstanding.amountMinor)} sub={d.limit(formatBirr(position.maxOutstanding.amountMinor))} tone={tone} />
        <StatCard label={d.trips} value={String(position.unsettledRides)} sub={d.limit(String(position.maxRides))} />
        <StatCard label={d.prepaid} value={formatBirr(position.prepaid.amountMinor)} sub={d.prepaidSub} />
        <StatCard
          label={d.cash}
          value={state === "OVERRIDE" && position.overrideUntil ? t.payments.state.allowedUntil(formatAddisDayMonth(position.overrideUntil)) : CASH_STATE_LABEL[state === "NEAR_LIMIT" ? "OK" : state]}
          sub={cashSub}
          tone={state === "OVERRIDE" ? "info" : tone === "plain" ? "success" : tone}
        />
      </CardGrid>

      <div className="flex flex-col gap-2">
        <div className="flex flex-wrap gap-2">
          <ActionButton primary icon={null} label={d.record} {...button("MANUAL_SETTLEMENT")} onClick={() => open({ kind: "pay" })} />
          <ActionButton icon={null} label={d.allow} {...button("CASH_OVERRIDE")} onClick={() => open({ kind: "allow" })} />
          {state === "OVERRIDE" ? <ActionButton icon={null} label={d.endOverride} {...button("CASH_OVERRIDE")} onClick={() => open({ kind: "endOverride" })} /> : null}
          <ActionButton icon={null} label={d.limits} {...button("CASH_LIMITS")} onClick={() => open({ kind: "limits" })} />
        </div>
        {position.ownLimits ? <p className="text-xs text-muted">{d.ownLimits}</p> : null}
      </div>
      {access.request || access.approve ? null : <RoleNote title={t.payments.readOnlyTitle} body={t.payments.readOnlyBody(access.myRoles)} />}
      <NoticeBanner notice={notice} />

      {pending.length ? (
        <Card className="flex flex-col gap-3 p-4.5">
          <SectionTitle title={d.pendingTitle} body={d.pendingBody} />
          <Table head={Object.values(d.col)} hiddenLast>
            {pending.map((x) => {
              const { title, sub } = describe(x);
              const mayDecide = access.approve && !x.mine;
              return (
                <tr key={x.id} className="border-t border-line">
                  <th scope="row" className={`${cell} min-w-44 font-normal`}>
                    <TwoLines top={title} sub={x.type === "MANUAL_SETTLEMENT" ? x.details.reference : sub} />
                  </th>
                  <td className={`${cell} whitespace-nowrap tabular-nums`}>{x.details.amount ? formatBirr(x.details.amount.amountMinor) : "—"}</td>
                  <td className={cell}>{personName(x)}</td>
                  <td className={`${cell} whitespace-nowrap`}>{expiresText(x)}</td>
                  <td className={cell}>
                    <span className="flex justify-end gap-2">
                      <button type="button" onClick={() => open({ kind: "review", approval: x })} className={cls.btnSecondary} aria-label={`${mayDecide ? t.payments.approvals.review : t.payments.approvals.open}: ${title}`}>
                        {mayDecide ? t.payments.approvals.review : t.payments.approvals.open}
                      </button>
                      {x.mine ? (
                        <button type="button" onClick={() => open({ kind: "withdraw", approval: x })} className={cls.btnSecondary} aria-label={`${t.payments.review.withdraw}: ${title}`}>
                          {t.payments.review.withdraw}
                        </button>
                      ) : null}
                    </span>
                  </td>
                </tr>
              );
            })}
          </Table>
        </Card>
      ) : null}

      <Trips driverId={driver.id} filter={filter} list={trips} waiting={live} canCorrect={access.request} onCorrect={(trip) => open({ kind: "correct", trip })} />
      <Transactions driverId={driver.id} list={transactions} />
      <History position={position} />

      {dialog?.kind === "pay" ? <PaymentDialog position={position} onClose={close} onSent={sent} /> : null}
      {dialog?.kind === "allow" ? <OverrideDialog position={position} onClose={close} onSent={sent} /> : null}
      {dialog?.kind === "endOverride" ? <EndOverrideDialog position={position} onClose={close} onSent={sent} /> : null}
      {dialog?.kind === "limits" ? (
        <LimitsDialog
          driver={{ id: driver.id, name: driver.name, ownLimits: position.ownLimits }}
          current={{ maxRides: position.maxRides, maxAmountMinor: position.maxOutstanding.amountMinor }}
          onClose={close}
          onSent={sent}
        />
      ) : null}
      {dialog?.kind === "correct" ? <CorrectionDialog trip={dialog.trip} onClose={close} onSent={sent} /> : null}
      {dialog?.kind === "review" ? <ApprovalDialog approval={dialog.approval} access={access} now={now} onClose={close} onNotice={setNotice} /> : null}
      {dialog?.kind === "withdraw" ? (
        <WithdrawDialog approval={dialog.approval} open onClose={close} onDone={() => setNotice({ tone: "success", text: t.payments.review.withdrawn })} />
      ) : null}
    </section>
  );
}

function Trips({ driverId, filter, list, waiting, canCorrect, onCorrect }: { driverId: string; filter: LiabilityFilter; list: List<Liability>; waiting: Approval[]; canCorrect: boolean; onCorrect: (trip: Liability) => void }) {
  const { items, hasMore, loadMore, loading, error } = usePaged<Liability>(list.page, (cursor) => listLiabilitiesAction(driverId, filter, cursor));
  const closed = filter === "CLOSED";
  const { trip, completed, cash, commission, owed, status, action } = d.tripCol;
  return (
    <Card className="flex flex-col gap-3 p-4.5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <SectionTitle title={closed ? d.closedTitle : d.openTitle} body={closed ? d.closedBody : d.openBody} />
        <StatusTabs
          label={d.tripTabs.label}
          current={filter}
          href={(value) => `/payments/drivers/${encodeURIComponent(driverId)}${value === "CLOSED" ? "?trips=closed" : ""}`}
          tabs={[
            { value: "OPEN", label: d.tripTabs.open },
            { value: "CLOSED", label: d.tripTabs.closed },
          ]}
        />
      </div>
      {list.error ? (
        <ErrorState message={list.error} />
      ) : items.length === 0 ? (
        <EmptyState message={closed ? d.closedEmpty : d.openEmpty} />
      ) : (
        <Table head={[trip, completed, cash, commission, closed ? status : owed, action]} hiddenLast>
          {items.map((x) => {
            const asked = waiting.some((a) => a.target.id === x.id);
            // Cancelled and written-off commission is final; a paid trip can still turn out to be wrong.
            const correctable = canCorrect && x.status !== "REVERSED" && x.status !== "WRITTEN_OFF";
            return (
              <tr key={x.id} className="border-t border-line">
                <th scope="row" className={`${cell} min-w-44 font-normal`}>
                  <TwoLines
                    top={`${x.route.code} · ${x.route.nameEn}`}
                    sub={
                      <>
                        <span className="whitespace-nowrap">{x.plate}</span> · <span lang="am">{x.route.nameAm}</span>
                      </>
                    }
                  />
                </th>
                <td className={`${cell} whitespace-nowrap`}>{formatAddisDateTime(x.completedAt)}</td>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>{formatBirr(x.cashFares.amountMinor)}</td>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>{formatBirr(x.amount.amountMinor)}</td>
                <td className={`${cell} whitespace-nowrap tabular-nums`}>
                  {closed ? (
                    <Pill tone={x.status === "SETTLED" ? "success" : "muted"} dot={false}>
                      {LIABILITY_STATUS_LABEL[x.status]}
                    </Pill>
                  ) : (
                    <TwoLines strong={x.status === "PARTIALLY_SETTLED"} top={formatBirr(x.outstanding.amountMinor)} sub={x.status === "PARTIALLY_SETTLED" ? d.partly : null} />
                  )}
                </td>
                <td className={`${cell} text-right whitespace-nowrap`}>
                  {asked ? (
                    <span className="text-xs text-muted">{d.correctWaiting}</span>
                  ) : correctable ? (
                    <button type="button" onClick={() => onCorrect(x)} className={cls.btnSecondary} aria-label={`${d.correct} ${x.route.code}, ${formatAddisDateTime(x.completedAt)}`}>
                      {d.correct}
                    </button>
                  ) : null}
                </td>
              </tr>
            );
          })}
        </Table>
      )}
      {!list.error && (hasMore || error) ? <LoadMore shown={d.showingTrips(items.length)} label={t.drivers.loadMore} hasMore={hasMore} loading={loading} error={error} onMore={loadMore} /> : null}
    </Card>
  );
}

function Transactions({ driverId, list }: { driverId: string; list: List<Transaction> }) {
  const { items, hasMore, loadMore, loading, error } = usePaged<Transaction>(list.page, (cursor) => listTransactionsAction(driverId, cursor));
  return (
    <Card className="flex flex-col gap-3 p-4.5">
      <SectionTitle title={d.txTitle} body={d.txBody} />
      {list.error ? (
        <ErrorState message={list.error} />
      ) : items.length === 0 ? (
        <EmptyState message={d.txEmpty} />
      ) : (
        <Table head={Object.values(d.txCol)}>
          {items.map((x) => (
            <tr key={x.id} className="border-t border-line">
              <td className={`${cell} whitespace-nowrap`}>{formatAddisDateTime(x.at)}</td>
              <td className={cell}>{TRANSACTION_LABEL[x.type] ?? codeText(x.type)}</td>
              <td className={`${cell} break-all text-muted`}>{x.reference ?? x.routeCode ?? "—"}</td>
              <td className={`${cell} font-semibold whitespace-nowrap tabular-nums`}>{formatBirr(x.amount.amountMinor)}</td>
            </tr>
          ))}
        </Table>
      )}
      {!list.error && (hasMore || error) ? <LoadMore shown={d.showingTx(items.length)} label={t.drivers.loadMore} hasMore={hasMore} loading={loading} error={error} onMore={loadMore} /> : null}
    </Card>
  );
}

function History({ position }: { position: DriverPosition }) {
  return (
    <Card className="flex flex-col gap-3 p-4.5">
      <SectionTitle title={d.historyTitle} body={d.historyBody} />
      {position.history.length ? (
        <ol className="flex flex-col divide-y divide-line rounded-control border border-line text-[13px]">
          {position.history.map((h, i) => (
            <li key={`${h.at}-${i}`} className="flex flex-wrap items-center gap-x-4 gap-y-1 px-4 py-3">
              <Pill tone={h.eligible ? "success" : "danger"} dot={false}>
                {h.eligible ? d.on : d.off}
              </Pill>
              <span className="whitespace-nowrap">{formatAddisDateTime(h.at)}</span>
              <span className="text-muted">
                {[h.reason ? historyReason(h.reason) : null, d.historyLine(h.unsettledRides, formatBirr(h.outstanding.amountMinor)), h.by].filter(Boolean).join(" · ")}
              </span>
            </li>
          ))}
        </ol>
      ) : (
        <EmptyState message={d.historyEmpty} />
      )}
    </Card>
  );
}
