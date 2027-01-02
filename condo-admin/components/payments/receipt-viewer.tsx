"use client";

import { AlertTriangle, X } from "lucide-react";
import type { ReactNode } from "react";

import { Modal } from "@/components/modal";
import { Banner, cls } from "@/components/ui";
import { FileStage } from "@/components/verification/file-stage";
import { viewReceiptAction } from "@/lib/actions/payments";
import type { ActionError } from "@/lib/api";
import type { Approval, EvidenceLink } from "@/lib/api-types-m4";
import { formatDay } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { t } from "@/lib/strings";

import { Facts } from "./parts";

const r = t.payments.review;

type Load = (id: string) => Promise<{ ok: true; data: EvidenceLink } | ActionError>;

/** The receipt of a transfer next to what was typed from it, in the document viewer of A02e. */
export function ReceiptViewer({ approval, open, onClose }: { approval: Approval; open: boolean; onClose: () => void }) {
  const { amount, reference, paidOn } = approval.details;
  return (
    <ReceiptStage
      id={approval.id}
      load={viewReceiptAction}
      name={approval.target.label}
      rows={[
        [r.amount, amount ? formatBirr(amount.amountMinor) : "—"],
        [r.reference, reference ?? "—"],
        [approval.type === "REFUND_SENT" ? r.sentOn : r.paidOn, paidOn ? formatDay(paidOn) : "—"],
      ]}
      open={open}
      onClose={onClose}
    />
  );
}

/** `load`: a stable function, such as a Server Action. */
export function ReceiptStage({ id, load, name, rows, open, onClose }: { id: string; load: Load; name: string; rows: [string, ReactNode][]; open: boolean; onClose: () => void }) {
  return (
    <Modal open={open} onClose={onClose} labelledBy="receipt-title" className="h-[min(48rem,calc(100vh-2rem))] w-[min(72rem,calc(100vw-2rem))] p-0">
      <div className="flex h-full flex-col md:flex-row">
        <FileStage id={id} load={load} label={t.payments.receipt.title} alt={`${t.payments.receipt.title}, ${name}`} />
        <aside className="flex w-full shrink-0 flex-col gap-4 overflow-y-auto p-5 md:w-85">
          <div className="flex items-start gap-2">
            <h2 id="receipt-title" className="flex-1 text-base font-bold">
              {t.documents.viewerTitle(t.payments.receipt.title, name)}
            </h2>
            <button type="button" onClick={onClose} className={cls.iconBtn} title={r.close}>
              <X size={16} aria-hidden />
              <span className="sr-only">{r.close}</span>
            </button>
          </div>
          <Facts rows={rows} />
          <Banner tone="warning">
            <AlertTriangle size={18} className="mt-px shrink-0" aria-hidden />
            <span>{t.payments.receipt.warning}</span>
          </Banner>
        </aside>
      </div>
    </Modal>
  );
}
