"use client";

import { FileText, Phone } from "lucide-react";
import Link from "next/link";
import { useState, type ReactNode } from "react";

import { PhoneLink, useChange } from "@/components/desk/parts";
import { Modal } from "@/components/modal";
import { NoticeBanner, TitledBanner, type Notice } from "@/components/pricing/parts";
import { Banner, Card, cls, EmptyState, ErrorState } from "@/components/ui";
import { problemText } from "@/components/verification/action-dialog";
import { Pill } from "@/components/verification/badges";
import { LoadMore, SearchBox, StatusTabs, usePaged } from "@/components/verification/list-parts";
import { listRefundsAction, recordRefundAction, refundContactAction, viewRefundReceiptAction } from "@/lib/actions/payments";
import { REFUND_FILTERS, type Page, type PaymentMethod, type Refund, type RefundFilter } from "@/lib/api-types-m4";
import { formatAddisDate, formatAddisDateTime, formatDay } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { addisDay, isDay, normaliseReference } from "@/lib/payments";
import type { PaymentAccess } from "@/lib/roles";
import { PAYMENT_METHOD_LABEL, PROVIDER_LABEL, REFUND_REASON_LABEL, REFUND_STATE_LABEL, t } from "@/lib/strings";

import { cell, ErrorBanner, Facts, SectionTitle, Table, TwoLines, wideSecondary } from "./parts";
import { ReceiptStage } from "./receipt-viewer";
import { DayField, invalid, RequestForm } from "./request-dialogs";
import { REFUND_TONE } from "./text";
import { MethodField, ReceiptField, ReferenceField, referenceError, useReceipt } from "./transfer-fields";
import { fieldError, useSubmission } from "./use-submission";

const r = t.payments.refunds;

const nameOf = (x: Refund) => x.passenger.name || r.noName;
/** Within a sentence. */
const toWhom = (x: Refund) => x.passenger.name || r.somebody;

/** A08e · Refunds to send and sent ones (Figma 164:333). Filter and search live in the URL. */
export function Refunds({
  filter,
  query,
  initial,
  error,
  approvalAbove,
  access,
}: {
  filter: RefundFilter;
  query: string;
  initial: Page<Refund> | null;
  error: string | null;
  /** In santim; a larger refund needs a second person. */ approvalAbove: number | null;
  access: PaymentAccess;
}) {
  const { items, hasMore, loadMore, loading, error: moreError } = usePaged<Refund>(initial, (cursor) => listRefundsAction(filter, query, cursor));
  const [opened, setOpened] = useState<{ refund: Refund; recording: boolean } | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const href = (value: string) => {
    const qs = new URLSearchParams({ status: value });
    if (query) qs.set("query", query);
    return `/payments/refunds?${qs}`;
  };
  const sent = filter === "SENT";
  const { col } = r;
  const close = () => setOpened(null);
  return (
    <div className="flex flex-col gap-4">
      <NoticeBanner notice={notice} />
      <Card className="flex flex-col gap-3 p-4.5">
        <SectionTitle title={r.title} body={r.order[filter]} />
        <div className="flex flex-wrap items-center gap-2">
          <div className="w-70 max-w-full">
            <SearchBox id="refund-query" label={r.search} value={query} params={{ status: filter }} />
          </div>
          <StatusTabs label={r.filterLabel} current={filter} href={href} tabs={REFUND_FILTERS.map((value) => ({ value, label: r.filters[value] }))} />
        </div>
        {error ? (
          <ErrorState message={error} />
        ) : items.length === 0 ? (
          <EmptyState message={query ? r.emptySearch : r.empty[filter]} />
        ) : (
          <Table head={[col.passenger, col.amount, col.why, col.booking, sent ? r.sentOn : col.since, col.state, col.action]} hiddenLast>
            {items.map((x) => (
              <tr key={x.id} className="border-t border-line">
                <th scope="row" className={`${cell} font-normal`}>
                  <TwoLines top={nameOf(x)} sub={<span className="whitespace-nowrap">{x.passenger.phoneMasked}</span>} />
                </th>
                <td className={`${cell} font-semibold whitespace-nowrap tabular-nums`}>{formatBirr(x.amount.amountMinor)}</td>
                <td className={cell}>{REFUND_REASON_LABEL[x.reason]}</td>
                <td className={`${cell} whitespace-nowrap`}>
                  <TwoLines top={x.booking.code} sub={formatAddisDateTime(x.booking.pickupAt)} />
                </td>
                <td className={`${cell} whitespace-nowrap`}>{x.sent ? formatDay(x.sent.sentOn) : formatAddisDate(x.owedSince)}</td>
                <td className={cell}>
                  <Pill tone={REFUND_TONE[x.state]} dot={false}>
                    {REFUND_STATE_LABEL[x.state]}
                  </Pill>
                </td>
                <td className={`${cell} text-right`}>
                  <button
                    type="button"
                    onClick={() => {
                      setNotice(null);
                      setOpened({ refund: x, recording: false });
                    }}
                    className={cls.btnSecondary}
                    aria-label={`${r.open}: ${nameOf(x)}, ${x.booking.code}`}
                  >
                    {r.open}
                  </button>
                </td>
              </tr>
            ))}
          </Table>
        )}
        {!error && items.length ? <LoadMore shown={r.showing(items.length)} label={t.drivers.loadMore} hasMore={hasMore} loading={loading} error={moreError} onMore={loadMore} /> : null}
      </Card>
      {!opened ? null : opened.recording ? (
        <RecordDialog
          refund={opened.refund}
          approvalAbove={approvalAbove}
          onClose={close}
          onSent={() => {
            setNotice({ tone: "success", text: opened.refund.needsApproval ? r.asked : r.done });
            close();
          }}
        />
      ) : (
        <RefundDialog refund={opened.refund} access={access} onClose={close} onRecord={() => setOpened({ refund: opened.refund, recording: true })} />
      )}
    </div>
  );
}

/** 164:613 · One refund and how to send it; 164:703 once it was sent. */
function RefundDialog({ refund: x, access, onClose, onRecord }: { refund: Refund; access: PaymentAccess; onClose: () => void; onRecord: () => void }) {
  const [phone, setPhone] = useState<string | null>(null);
  const [receipt, setReceipt] = useState(false);
  const { run, pending, error } = useChange();
  const { payment, booking, sent } = x;
  const provider = PROVIDER_LABEL[payment.provider];
  const why = REFUND_REASON_LABEL[x.reason];
  const amount = formatBirr(x.amount.amountMinor);
  const showPhone = () =>
    run(async () => {
      const res = await refundContactAction(x.id);
      if (res.ok) setPhone(res.data.phone);
      return res;
    });
  const long = (text: string) => <span className="break-all">{text}</span>;
  const rows: [string, ReactNode][] = [
    [r.booking, `${booking.code} · ${booking.routeCode} · ${formatAddisDateTime(booking.pickupAt)}`],
    [r.paid, r.paidAt(formatBirr(payment.amount.amountMinor), formatAddisDateTime(payment.at))],
    [r.number, long(payment.reference)],
  ];
  if (payment.providerReference) rows.push([r.providerNumber(provider), long(payment.providerReference)]);
  if (sent)
    rows.push(
      [r.sent, r.sentHow(PAYMENT_METHOD_LABEL[sent.method], formatDay(sent.sentOn))],
      [r.reference, long(sent.reference)],
      [r.recordedBy, `${sent.recordedBy.name}, ${formatAddisDateTime(sent.recordedAt)}`],
    );
  else rows.push([r.phone, phone ? <PhoneLink key="phone" phone={phone} /> : x.passenger.phoneMasked]);
  return (
    <Modal open onClose={onClose} labelledBy="refund-title">
      <div className="flex flex-col gap-4">
        <div className="flex flex-col gap-2">
          <h2 id="refund-title" className="text-base font-bold">
            {r.back(amount, toWhom(x))}
          </h2>
          <p className="text-[13px] text-muted">{sent ? r.ended(why) : r.waiting(why, formatAddisDateTime(x.owedSince))}</p>
        </div>
        <Facts rows={rows} />
        {sent ? (
          <button type="button" onClick={() => setReceipt(true)} className={`${wideSecondary} w-full justify-start px-3.5`}>
            <FileText size={16} aria-hidden />
            {r.openReceipt}
          </button>
        ) : access.request && !phone ? (
          <div className="flex flex-col gap-1.5">
            <button type="button" disabled={pending} onClick={showPhone} className={`${wideSecondary} w-full justify-start px-3.5`}>
              <Phone size={16} aria-hidden />
              {pending ? t.common.loading : r.showPhone}
            </button>
            <p className="text-xs text-muted">{r.recorded}</p>
          </div>
        ) : null}
        {error ? <ErrorBanner>{problemText(error)}</ErrorBanner> : null}
        {x.state === "TO_SEND" ? (
          <Banner tone="warning">
            <span>{r.how(provider)}</span>
          </Banner>
        ) : x.state === "WAITS_FOR_APPROVAL" ? (
          <TitledBanner tone="info" title={r.approvalTitle}>
            {r.approvalBody}{" "}
            <Link href="/payments/approvals" className="font-semibold underline">
              {r.toApprovals}
            </Link>
          </TitledBanner>
        ) : null}
        <div className="flex flex-wrap justify-end gap-2">
          <button type="button" onClick={onClose} className={wideSecondary}>
            {r.close}
          </button>
          {x.state === "TO_SEND" && access.request ? (
            <button type="button" onClick={onRecord} className={cls.btnPrimary}>
              {r.record}
            </button>
          ) : null}
        </div>
      </div>
      {sent ? (
        <ReceiptStage
          id={x.id}
          load={viewRefundReceiptAction}
          name={nameOf(x)}
          rows={[
            [t.payments.review.amount, amount],
            [r.reference, sent.reference],
            [r.sentOn, formatDay(sent.sentOn)],
          ]}
          open={receipt}
          onClose={() => setReceipt(false)}
        />
      ) : null}
    </Modal>
  );
}

/** 164:643 · The money was sent; 164:677 when a second person has to look at it. */
function RecordDialog({ refund: x, approvalAbove, onClose, onSent }: { refund: Refund; approvalAbove: number | null; onClose: () => void; onSent: () => void }) {
  const f = t.payments.form;
  const [today] = useState(() => addisDay(Date.now()));
  const earliest = addisDay(Date.parse(x.owedSince));
  const [method, setMethod] = useState<PaymentMethod>("BANK_TRANSFER");
  const [reference, setReference] = useState("");
  const [sentOn, setSentOn] = useState(today);
  const { submit, pending, error, setError } = useSubmission();
  const receipt = useReceipt((problem) => setError(problem ? invalid({ evidenceId: problem }) : null));
  const send = () => {
    const refused = invalid({
      reference: referenceError(reference),
      sentOn: isDay(sentOn) && sentOn <= today && sentOn >= earliest ? undefined : f.refund.sentOnInvalid,
      evidenceId: receipt.chosen ? undefined : f.pay.receiptMissing,
    });
    if (refused) return setError(refused);
    const input = { method, reference: normaliseReference(reference), sentOn };
    submit({ ...input, file: receipt.fingerprint }, (key) => receipt.send(key, (evidenceId) => recordRefundAction(x.id, { ...input, evidenceId }, key)), onSent);
  };
  const what = f.refund.body(formatBirr(x.amount.amountMinor), toWhom(x), x.booking.code);
  return (
    <RequestForm
      id="refund"
      title={f.refund.title}
      body={`${what} ${x.needsApproval ? f.refund.together(approvalAbove === null ? null : formatBirr(approvalAbove)) : f.refund.alone}`}
      fields={["reference", "sentOn", "evidenceId"]}
      error={error}
      pending={pending}
      status={receipt.uploading ? f.pay.uploading : null}
      sendLabel={x.needsApproval ? undefined : f.refund.send}
      sendingLabel={x.needsApproval ? undefined : f.refund.sending}
      onSubmit={send}
      onClose={onClose}
    >
      <MethodField id="refund-method" label={f.refund.method} value={method} onChange={setMethod} />
      <ReferenceField id="refund-reference" value={reference} onChange={setReference} error={fieldError(error, "reference")} />
      <DayField id="refund-day" label={f.refund.sentOn} value={sentOn} min={earliest} max={today} onChange={setSentOn} error={fieldError(error, "sentOn")} />
      <ReceiptField id="refund-receipt" receipt={receipt} disabled={pending} error={fieldError(error, "evidenceId")} />
    </RequestForm>
  );
}
