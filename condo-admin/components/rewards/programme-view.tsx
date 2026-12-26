"use client";

import { Clock, Wallet } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";

import { Panel, Rows } from "@/components/desk/parts";
import { cell, Table, TwoLines, wideSecondary } from "@/components/payments/parts";
import { invalid, reasonError, RequestForm, TextArea } from "@/components/payments/request-dialogs";
import { fieldError, useAttempt, useSubmission } from "@/components/payments/use-submission";
import { AmountField, NoticeBanner, TitledBanner, type Notice } from "@/components/pricing/parts";
import { Banner, Card, EmptyState, ErrorState } from "@/components/ui";
import { ActionButton } from "@/components/verification/action-button";
import { ActionDialog } from "@/components/verification/action-dialog";
import { Pill } from "@/components/verification/badges";
import { LoadMore, usePaged } from "@/components/verification/list-parts";
import { changeProgrammeAction, discardProgrammeAction, givenRewardsAction, requestBudgetAction, requestStartAction, requestTakeBackAction } from "@/lib/actions/rewards";
import type { GivenPage, GivenReward, RewardProgramme, RewardProgrammeDetail } from "@/lib/api-types-m7c";
import { formatAddisDateTime } from "@/lib/format";
import { formatBirr, parseHundredths } from "@/lib/money";
import { BUDGET_MAX, runsDry, share } from "@/lib/rewards";
import type { RewardAccess } from "@/lib/roles";
import { categoryLabel, t } from "@/lib/strings";

import { BudgetBar, Crumbs, listHref, StatePill } from "./parts";
import { givenFor, givenText, goalText, rewardText, runsText } from "./text";

const r = t.rewards;
const d = r.detail;

type Dialog = "start" | "discard" | "budget" | "pause" | "resume" | "end";

/** A12a (Figma 106:337) · One programme: how it stands, its rules and who received something. */
export function ProgrammeView({ detail, given, givenError, access, today }: { detail: RewardProgrammeDetail; given: GivenPage | null; givenError: string | null; access: RewardAccess; today: string }) {
  const { programme: p, openRequests } = detail;
  const router = useRouter();
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const attempt = useAttempt();
  const open = (next: Dialog) => {
    setNotice(null);
    setDialog(next);
  };
  const close = () => setDialog(null);
  const say = (text: string) => setNotice({ tone: "success", text });

  const waitsStart = openRequests.includes("REWARD_START");
  const waitsBudget = openRequests.includes("REWARD_BUDGET");
  const draft = p.status === "DRAFT";
  const live = p.status === "ACTIVE" || p.status === "PAUSED";
  const ask = (waits: boolean) => ({ allowed: access.request && !waits, needs: access.request ? d.asked : access.needsRequest });
  const manage = { allowed: access.manage && !waitsStart, needs: access.manage ? d.asked : access.needsManage };
  const change = (kind: "pause" | "resume" | "end", done: string) => ({
    open: dialog === kind,
    onClose: close,
    id: `reward-${kind}`,
    text: { field: "reason", label: r.change.reason, maxLength: 500 },
    onConfirm: async ({ text }: { text: string }) => {
      const res = await changeProgrammeAction(p.id, kind, text);
      if (res.ok) say(done);
      return res;
    },
  });

  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold tracking-tight">{p.nameEn}</h1>
        <Crumbs audience={p.audience} name={`${r.forWhom[p.audience]} · ${runsText(p)}`} />
      </header>

      <div className="flex flex-wrap items-center gap-x-3 gap-y-3">
        <StatePill programme={p} today={today} />
        <span className="text-[13px] text-muted">
          {[detail.approvedBy ? d.approved(detail.createdBy, detail.approvedBy) : d.written(detail.createdBy), detail.endedAt ? d.ended(formatAddisDateTime(detail.endedAt)) : null].filter(Boolean).join(" · ")}
        </span>
        <div className="ml-auto flex flex-wrap gap-2">
          {draft ? (
            <>
              <ActionButton icon={null} label={d.discard} {...manage} onClick={() => open("discard")} />
              <ActionButton icon={null} label={d.edit} {...manage} onClick={() => router.push(`/rewards/${encodeURIComponent(p.id)}/edit`)} />
              <ActionButton primary icon={null} label={d.start} {...ask(waitsStart)} onClick={() => open("start")} />
            </>
          ) : null}
          {live ? (
            <>
              <ActionButton icon={null} label={d.raise} {...ask(waitsBudget)} onClick={() => open("budget")} />
              {p.status === "ACTIVE" ? (
                <ActionButton icon={null} label={d.pause} {...manage} onClick={() => open("pause")} />
              ) : (
                <ActionButton icon={null} label={d.resume} {...manage} onClick={() => open("resume")} />
              )}
              <ActionButton icon={null} label={d.end} {...manage} onClick={() => open("end")} />
            </>
          ) : null}
        </div>
      </div>

      <NoticeBanner notice={notice} />
      {waitsStart || waitsBudget ? (
        <Banner tone="info">
          <Clock size={18} className="mt-px shrink-0" aria-hidden />
          <span>
            {waitsStart ? d.waitingStart : d.waitingBudget}{" "}
            {access.finance ? (
              <Link href="/payments/approvals" className="font-semibold underline focus-visible:outline-2 focus-visible:outline-teal">
                {d.approvals}
              </Link>
            ) : null}
          </span>
        </Banner>
      ) : null}
      {p.status === "PAUSED" && p.outOfBudget ? (
        <TitledBanner tone="warning" title={d.noBudgetTitle}>
          {d.noBudget(detail.waitingForBudget)}
        </TitledBanner>
      ) : null}
      {runsDry(p) && !waitsBudget ? (
        <TitledBanner tone="warning" title={d.runsDryTitle}>
          {p.kind === "CASHBACK" ? d.runsDryCashback : d.runsDry}
        </TitledBanner>
      ) : null}

      <div className="grid items-start gap-5 xl:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
        {draft ? null : <Given programme={p} page={given} error={givenError} access={access} onSent={() => say(r.ask.sent)} onOpen={() => setNotice(null)} />}
        <div className={`flex flex-col gap-5 ${draft ? "xl:col-span-2 xl:max-w-xl" : ""}`}>
          <BudgetPanel programme={p} />
          <Rules programme={p} />
        </div>
      </div>

      <ActionDialog
        open={dialog === "start"}
        onClose={close}
        id="reward-start"
        title={r.ask.startTitle}
        body={r.ask.startBody(formatBirr(p.budget.amountMinor))}
        confirmLabel={r.ask.confirm}
        text={{ field: "reason", label: r.change.reason, maxLength: 500 }}
        onConfirm={async ({ text }) => {
          const res = await attempt(["start", p.id, p.version, text], (key) => requestStartAction(p.id, p.version, text, key));
          if (res.ok) say(r.ask.sent);
          return res;
        }}
      />
      <ActionDialog
        open={dialog === "discard"}
        onClose={close}
        id="reward-discard"
        title={r.change.discardTitle}
        body={r.change.discardBody}
        tone="danger"
        confirmLabel={d.discard}
        onConfirm={async () => {
          const res = await discardProgrammeAction(p.id);
          if (res.ok) router.push(listHref(p.audience));
          return res;
        }}
      />
      <ActionDialog {...change("pause", r.change.paused)} title={r.change.pauseTitle} body={r.change.pauseBody} confirmLabel={d.pause} />
      <ActionDialog {...change("resume", r.change.resumed)} title={r.change.resumeTitle} body={r.change.resumeBody} confirmLabel={d.resume} />
      <ActionDialog
        {...change("end", r.change.ended)}
        title={r.change.endTitle}
        body={detail.waitingForBudget ? `${r.change.endBody} ${r.change.endWaiting(detail.waitingForBudget)}` : r.change.endBody}
        tone="danger"
        confirmLabel={d.end}
      />
      {dialog === "budget" ? (
        <BudgetDialog
          programme={p}
          onClose={close}
          onSent={() => {
            close();
            say(r.ask.sent);
          }}
        />
      ) : null}
    </section>
  );
}

function BudgetPanel({ programme: p }: { programme: RewardProgramme }) {
  const percent = share(p.budgetUsed.amountMinor, p.budget.amountMinor);
  return (
    <Panel title={d.budget}>
      <BudgetBar percent={percent} warn={p.outOfBudget || runsDry(p)} />
      <p className="text-[13px] text-muted tabular-nums">{p.status === "DRAFT" ? `${formatBirr(p.budget.amountMinor)}, ${r.notStarted}` : d.usedOf(formatBirr(p.budgetUsed.amountMinor), formatBirr(p.budget.amountMinor))}</p>
      {p.kind === "COMMISSION_FREE_JOURNEY" ? <p className="text-xs text-muted">{d.setAside}</p> : null}
    </Panel>
  );
}

function Rules({ programme: p }: { programme: RewardProgramme }) {
  const drivers = p.audience === "DRIVERS";
  const rows: [string, string][] = [
    [d.rule.goal, goalText(p)],
    [d.rule.reward, rewardText(p)],
  ];
  if (p.kind !== "CASH_REWARD") rows.push([d.rule.valid, p.validDays ? d.days(p.validDays) : d.noEnd]);
  if (p.perPersonCap) rows.push([d.rule.cap, d.perPerson(formatBirr(p.perPersonCap.amountMinor))]);
  if (p.kind !== "REFERRAL") rows.push([d.rule.routes, p.routes.length ? p.routes.map((x) => x.code).join(", ") : d.all]);
  if (drivers) rows.push([d.rule.vehicles, p.vehicleCategories.length ? p.vehicleCategories.map(categoryLabel).join(", ") : d.all], [d.rule.riders, d.riders(p.minRiders ?? 1)]);
  if (p.kind !== "REFERRAL") rows.push([d.rule.time, p.peakOnly ? d.peak : d.allDay]);
  if (drivers) rows.push([d.rule.others, p.stackable ? d.together : d.alone]);
  return (
    <Panel title={d.rules}>
      <p className="text-[13px]" lang="am">
        {p.nameAm}
      </p>
      <Rows rows={rows} />
    </Panel>
  );
}

const GIVEN_TONE = { PAID: "success", ACTIVE: "info", USED: "success", EXPIRED: "muted", TAKEN_BACK: "danger" } as const;

function Given({ programme: p, page, error, access, onSent, onOpen }: { programme: RewardProgramme; page: GivenPage | null; error: string | null; access: RewardAccess; onSent: () => void; onOpen: () => void }) {
  const list = usePaged<GivenReward>(page, (cursor) => givenRewardsAction(p.id, cursor));
  const [taking, setTaking] = useState<GivenReward | null>(null);
  const attempt = useAttempt();
  return (
    <Card className="flex flex-col gap-3 overflow-hidden p-5">
      <h2 className="text-sm font-bold">{d.givenTitle}</h2>
      {error ? (
        <ErrorState message={error} />
      ) : list.items.length === 0 ? (
        <EmptyState icon={<Wallet size={20} aria-hidden />} message={d.givenEmpty} />
      ) : (
        <>
          <Table head={[d.given[p.audience], d.given.at, d.given.reward, d.given.action]} hiddenLast>
            {list.items.map((x) => (
              <tr key={x.id} className="border-t border-line">
                <th scope="row" className={`${cell} font-normal`}>
                  <TwoLines
                    top={
                      p.audience === "DRIVERS" ? (
                        <Link href={`/payments/drivers/${encodeURIComponent(x.personId)}`} className="hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
                          {x.person}
                        </Link>
                      ) : (
                        x.person
                      )
                    }
                    sub={[givenFor(x, p.period), x.phoneMasked].filter(Boolean).join(" · ")}
                  />
                </th>
                <td className={`${cell} whitespace-nowrap`}>{formatAddisDateTime(x.at)}</td>
                <td className={`${cell} font-semibold whitespace-nowrap tabular-nums`}>{givenText(x)}</td>
                <td className={`${cell} text-right`}>
                  {x.takeBackRequested ? (
                    <Pill tone="info" dot={false}>
                      {d.takeBackAsked}
                    </Pill>
                  ) : (x.status === "PAID" || x.status === "ACTIVE") && access.request ? (
                    <button
                      type="button"
                      onClick={() => {
                        onOpen();
                        setTaking(x);
                      }}
                      className={wideSecondary}
                      aria-label={`${d.takeBack}: ${x.person}`}
                    >
                      {d.takeBack}
                    </button>
                  ) : (
                    <Pill tone={GIVEN_TONE[x.status]} dot={false}>
                      {d.status[x.status]}
                    </Pill>
                  )}
                </td>
              </tr>
            ))}
          </Table>
          {list.hasMore || list.error ? <LoadMore shown={d.showing(list.items.length)} label={t.drivers.loadMore} hasMore={list.hasMore} loading={list.loading} error={list.error} onMore={list.loadMore} /> : null}
        </>
      )}
      <ActionDialog
        open={!!taking}
        onClose={() => setTaking(null)}
        id="reward-take-back"
        title={taking ? r.ask.takeBackTitle(taking.person) : ""}
        body={taking ? `${givenText(taking)}. ${r.ask.takeBackBody}` : null}
        confirmLabel={r.ask.confirm}
        text={{ field: "reason", label: r.change.reason, maxLength: 500 }}
        onConfirm={async ({ text }) => {
          const res = await attempt(["back", taking!.id, text], (key) => requestTakeBackAction(taking!.id, text, key));
          if (res.ok) onSent();
          return res;
        }}
      />
    </Card>
  );
}

function BudgetDialog({ programme: p, onClose, onSent }: { programme: RewardProgramme; onClose: () => void; onSent: () => void }) {
  const now = p.budget.amountMinor;
  const [amount, setAmount] = useState("");
  const [reason, setReason] = useState("");
  const { submit, pending, error, setError } = useSubmission();
  const send = () => {
    const minor = parseHundredths(amount);
    const refused = invalid({ budget: minor === null || minor <= now || minor > BUDGET_MAX ? r.ask.budgetHigher(formatBirr(now), formatBirr(BUDGET_MAX)) : undefined, reason: reasonError(reason) });
    if (refused || minor === null) return setError(refused);
    submit({ minor, reason }, (key) => requestBudgetAction(p.id, minor, reason, key), onSent);
  };
  return (
    <RequestForm
      id="reward-budget"
      title={r.ask.budgetTitle}
      body={r.ask.budgetBody(formatBirr(now), formatBirr(p.budgetUsed.amountMinor))}
      fields={["budget", "reason"]}
      error={error}
      pending={pending}
      onSubmit={send}
      onClose={onClose}
    >
      <AmountField id="reward-budget-amount" label={r.ask.budget} value={amount} onChange={setAmount} error={fieldError(error, "budget")} autoFocus />
      <TextArea id="reward-budget-reason" label={r.change.reason} value={reason} onChange={setReason} error={fieldError(error, "reason")} />
    </RequestForm>
  );
}
