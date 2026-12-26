"use client";

import Link from "next/link";
import { useState } from "react";

import { NoticeBanner, type Notice } from "@/components/pricing/parts";
import { Card, cls, EmptyState, ErrorState } from "@/components/ui";
import { Pill } from "@/components/verification/badges";
import { LoadMore, usePaged } from "@/components/verification/list-parts";
import { listApprovalsAction } from "@/lib/actions/payments";
import type { Approval, Page } from "@/lib/api-types-m4";
import { statusNow } from "@/lib/payments";
import type { PaymentAccess } from "@/lib/roles";
import { APPROVAL_STATUS_LABEL, t } from "@/lib/strings";

import { ApprovalDialog } from "./approval-dialog";
import { cell, SectionTitle, Table, TwoLines } from "./parts";
import { APPROVAL_TONE, describe, effect, expiresText, isGeneral, personName } from "./text";

const a = t.payments.approvals;

type List = { page: Page<Approval> | null; error: string | null };

/** A08b · Requests that wait for a second person, then the decided ones (Figma 83:732). */
export function Approvals({ waiting, decided, now, access }: { waiting: List; /** Latest decision first. */ decided: List; now: number; access: PaymentAccess }) {
  const [opened, setOpened] = useState<Approval | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const open = (x: Approval) => {
    setNotice(null);
    setOpened(x);
  };
  const pending = usePaged<Approval>(waiting.page, (cursor) => listApprovalsAction("PENDING", cursor));
  const closed = usePaged<Approval>(decided.page, (cursor) => listApprovalsAction("DECIDED", cursor));
  const { request, target, effect: effectCol, by, expires, decidedBy, result, action } = a.col;

  return (
    <div className="flex flex-col gap-4">
      <NoticeBanner notice={notice} />
      <Card className="flex flex-col gap-3 p-4.5">
        <SectionTitle title={a.waitingTitle} body={a.waitingBody} />
        {waiting.error ? (
          <ErrorState message={waiting.error} />
        ) : pending.items.length ? (
          <>
            <Table head={[request, target, effectCol, by, expires, action]} hiddenLast>
              {pending.items.map((x) => {
                const expired = statusNow(x, now) === "EXPIRED";
                const mayDecide = access.approve && !x.mine && !expired;
                const { title, sub } = describe(x);
                return (
                  <tr key={x.id} className="border-t border-line">
                    <Request title={title} sub={sub} />
                    <Target approval={x} />
                    <td className={`${cell} min-w-44`}>{effect(x)}</td>
                    <td className={cell}>{personName(x)}</td>
                    <td className={`${cell} whitespace-nowrap`}>{expired ? <Pill tone="muted" dot={false}>{APPROVAL_STATUS_LABEL.EXPIRED}</Pill> : expiresText(x)}</td>
                    <td className={`${cell} text-right`}>
                      <button type="button" onClick={() => open(x)} className={cls.btnSecondary} aria-label={`${mayDecide ? a.review : a.open}: ${title}, ${x.target.label}`}>
                        {mayDecide ? a.review : a.open}
                      </button>
                      {x.mine ? <span className="mt-1 block text-[11px] whitespace-nowrap text-muted">{a.own}</span> : null}
                    </td>
                  </tr>
                );
              })}
            </Table>
            <More list={pending} count={pending.items.length} />
          </>
        ) : (
          <EmptyState message={a.waitingEmpty} />
        )}
      </Card>

      <Card className="flex flex-col gap-3 p-4.5">
        <SectionTitle title={a.decidedTitle} body={a.decidedBody} />
        {decided.error ? (
          <ErrorState message={decided.error} />
        ) : closed.items.length ? (
          <>
            <Table head={[request, target, by, decidedBy, result, action]} hiddenLast>
              {closed.items.map((x) => {
                const { title, sub } = describe(x);
                return (
                  <tr key={x.id} className="border-t border-line">
                    <Request title={title} sub={sub} />
                    <Target approval={x} />
                    <td className={cell}>{personName(x)}</td>
                    <td className={cell}>{x.decidedBy?.name ?? a.nobody}</td>
                    <td className={cell}>
                      <Pill tone={APPROVAL_TONE[x.status]} dot={false}>
                        {APPROVAL_STATUS_LABEL[x.status]}
                      </Pill>
                    </td>
                    <td className={`${cell} text-right`}>
                      <button type="button" onClick={() => open(x)} className={cls.btnSecondary} aria-label={`${a.open}: ${title}, ${x.target.label}`}>
                        {a.open}
                      </button>
                    </td>
                  </tr>
                );
              })}
            </Table>
            <More list={closed} count={closed.items.length} />
          </>
        ) : (
          <EmptyState message={a.decidedEmpty} />
        )}
      </Card>
      {opened ? <ApprovalDialog key={opened.id} approval={opened} access={access} now={now} onClose={() => setOpened(null)} onNotice={setNotice} /> : null}
    </div>
  );
}

const More = ({ list, count }: { list: ReturnType<typeof usePaged<Approval>>; count: number }) =>
  list.hasMore || list.error ? <LoadMore shown={a.showing(count)} label={t.drivers.loadMore} hasMore={list.hasMore} loading={list.loading} error={list.error} onMore={list.loadMore} /> : null;

function Request({ title, sub }: { title: string; sub: string }) {
  return (
    <th scope="row" className={`${cell} min-w-44 font-normal`}>
      <TwoLines top={title} sub={sub} />
    </th>
  );
}

/** The driver or the programme, as a link when the request names them directly. A correction names the trip's commission instead. */
function Target({ approval: x }: { approval: Approval }) {
  return (
    <td className={cell}>
      {isGeneral(x) ? (
        a.everybody
      ) : x.target.type === "DRIVER" ? (
        <Link href={`/payments/drivers/${encodeURIComponent(x.target.id)}`} className="font-medium hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
          {x.target.label}
        </Link>
      ) : x.target.type === "REWARD_PROGRAMME" ? (
        <Link href={`/rewards/${encodeURIComponent(x.target.id)}`} className="font-medium hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">
          {x.target.label}
        </Link>
      ) : (
        x.target.label
      )}
    </td>
  );
}
