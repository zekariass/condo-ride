"use client";

import { AlertTriangle, X } from "lucide-react";

import { Modal } from "@/components/modal";
import { Banner, cls } from "@/components/ui";
import { FileStage } from "@/components/verification/file-stage";
import { viewReceiptAction } from "@/lib/actions/payments";
import type { Approval } from "@/lib/api-types-m4";
import { formatDay } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { t } from "@/lib/strings";

import { Facts } from "./parts";

const r = t.payments.review;

/** The receipt of a payment next to what was typed from it, in the document viewer of A02e. */
export function ReceiptViewer({ approval, open, onClose }: { approval: Approval; open: boolean; onClose: () => void }) {
  const { amount, reference, paidOn } = approval.details;
  return (
    <Modal open={open} onClose={onClose} labelledBy="receipt-title" className="h-[min(48rem,calc(100vh-2rem))] w-[min(72rem,calc(100vw-2rem))] p-0">
      <div className="flex h-full flex-col md:flex-row">
        <FileStage id={approval.id} load={viewReceiptAction} label={t.payments.receipt.title} alt={`${t.payments.receipt.title}, ${approval.target.label}`} />
        <aside className="flex w-full shrink-0 flex-col gap-4 overflow-y-auto p-5 md:w-85">
          <div className="flex items-start gap-2">
            <h2 id="receipt-title" className="flex-1 text-base font-bold">
              {t.documents.viewerTitle(t.payments.receipt.title, approval.target.label)}
            </h2>
            <button type="button" onClick={onClose} className={cls.iconBtn} title={r.close}>
              <X size={16} aria-hidden />
              <span className="sr-only">{r.close}</span>
            </button>
          </div>
          <Facts
            rows={[
              [r.amount, amount ? formatBirr(amount.amountMinor) : "—"],
              [r.reference, reference ?? "—"],
              [r.paidOn, paidOn ? formatDay(paidOn) : "—"],
            ]}
          />
          <Banner tone="warning">
            <AlertTriangle size={18} className="mt-px shrink-0" aria-hidden />
            <span>{t.payments.receipt.warning}</span>
          </Banner>
        </aside>
      </div>
    </Modal>
  );
}
