"use client";

import { AlertCircle, X } from "lucide-react";
import { useState, useTransition } from "react";

import { Modal } from "@/components/modal";
import { describedBy } from "@/components/routes/field";
import { Banner, cls } from "@/components/ui";
import { approveDocumentAction, rejectDocumentAction, viewDocumentAction } from "@/lib/actions/verification";
import type { ActionError } from "@/lib/api";
import { EXPIRY_REQUIRED, type ChecklistItem } from "@/lib/api-types-m2";
import { formatAddisDateTime, formatDay } from "@/lib/format";
import { DOCUMENT_TYPE_LABEL, t } from "@/lib/strings";

import { problemText } from "./action-dialog";
import { DocumentStatusBadge } from "./badges";
import { FileStage } from "./file-stage";

/**
 * A02e document viewer (Figma 60:64). The signed link (5 minutes, audited by the API) is fetched when the viewer
 * opens and lives only in this component's state: it is never put in a URL of the console, stored or logged, and
 * there is no "open in new tab". Images and PDFs can be zoomed and rotated, since officers read small print.
 */
export function DocumentViewer({
  item,
  driverName,
  decidable,
  onClose,
}: {
  item: ChecklistItem | null;
  driverName: string;
  decidable: boolean;
  onClose: () => void;
}) {
  return (
    <Modal open={!!item?.document} onClose={onClose} labelledBy="doc-viewer-title" className="h-[min(48rem,calc(100vh-2rem))] w-[min(72rem,calc(100vw-2rem))] p-0">
      {item?.document ? <Viewer item={item} driverName={driverName} decidable={decidable} onClose={onClose} /> : null}
    </Modal>
  );
}

function Viewer({ item, driverName, decidable, onClose }: { item: ChecklistItem; driverName: string; decidable: boolean; onClose: () => void }) {
  const doc = item.document!;
  const d = t.documents;
  const label = DOCUMENT_TYPE_LABEL[item.type];

  return (
    <div className="flex h-full flex-col md:flex-row">
      <FileStage id={doc.id} load={viewDocumentAction} label={label} alt={`${label}, ${driverName}`} />

      <aside className="flex w-full shrink-0 flex-col gap-4 overflow-y-auto p-5 md:w-85">
        <div className="flex items-start gap-2">
          <h2 id="doc-viewer-title" className="flex-1 text-base font-bold">
            {d.viewerTitle(label, driverName)}
          </h2>
          <button type="button" onClick={onClose} className={cls.iconBtn} title={d.close}>
            <X size={16} aria-hidden />
            <span className="sr-only">{d.close}</span>
          </button>
        </div>
        <DocumentStatusBadge status={doc.status} />
        <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-2 text-[13px]">
          <dt className="text-muted">{d.details.driver}</dt>
          <dd className="font-medium">{driverName}</dd>
          {doc.documentNumber ? (
            <>
              <dt className="text-muted">{d.details.number}</dt>
              <dd className="font-mono font-medium">{doc.documentNumber}</dd>
            </>
          ) : null}
          {doc.uploadedAt ? (
            <>
              <dt className="text-muted">{d.details.uploaded}</dt>
              <dd>{formatAddisDateTime(doc.uploadedAt)}</dd>
            </>
          ) : null}
          <dt className="text-muted">{d.details.file}</dt>
          <dd>{d.fileKind(doc.contentType)}</dd>
          {doc.reviewedAt ? (
            <>
              <dt className="text-muted">{d.details.reviewed}</dt>
              <dd>
                {doc.reviewedByName ? `${doc.reviewedByName} · ` : ""}
                {formatAddisDateTime(doc.reviewedAt)}
              </dd>
            </>
          ) : null}
          {doc.rejectionReason ? (
            <>
              <dt className="text-muted">{d.details.rejection}</dt>
              <dd>{doc.rejectionReason}</dd>
            </>
          ) : null}
        </dl>
        {decidable ? <Decision item={item} onDone={onClose} /> : doc.status === "PENDING" ? <p className="text-xs text-muted">{d.cantDecide}</p> : null}
      </aside>
    </div>
  );
}

function Decision({ item, onDone }: { item: ChecklistItem; onDone: () => void }) {
  const doc = item.document!;
  const d = t.documents;
  const expiryRequired = EXPIRY_REQUIRED.includes(item.type);
  const showExpiry = expiryRequired || !!doc.expiresOn;
  const [expiresOn, setExpiresOn] = useState(doc.expiresOn ?? "");
  const [reason, setReason] = useState("");
  const [error, setError] = useState<{ action: "approve" | "reject"; err: ActionError } | null>(null);
  const [pending, start] = useTransition();
  const [which, setWhich] = useState<"approve" | "reject" | null>(null);

  function decide(action: "approve" | "reject") {
    setError(null);
    setWhich(action);
    start(async () => {
      const res = action === "approve" ? await approveDocumentAction(doc.id, showExpiry ? expiresOn : "", expiryRequired) : await rejectDocumentAction(doc.id, reason);
      if (res.ok) onDone();
      else setError({ action, err: res });
    });
  }

  const expiryError = error?.action === "approve" ? error.err.fieldErrors?.expiresOn : undefined;
  const reasonError = error?.action === "reject" ? error.err.fieldErrors?.reason : undefined;
  const other = error && !expiryError && !reasonError ? problemText(error.err) : null;
  const expiryHint = d.expiresHint(doc.expiresOn ? formatDay(doc.expiresOn) : null);

  return (
    <div className="flex flex-col gap-4 border-t border-line pt-4">
      {item.type === "PHOTO" ? <p className="text-xs text-muted">{d.photoShown}</p> : null}
      {showExpiry ? (
        <div className="flex flex-col gap-1.5">
          <label htmlFor="doc-expires" className={cls.label}>
            {d.expiresOn(expiryRequired)}
          </label>
          <input
            id="doc-expires"
            type="date"
            value={expiresOn}
            onChange={(e) => setExpiresOn(e.target.value)}
            aria-invalid={!!expiryError || undefined}
            aria-describedby={describedBy("doc-expires", expiryError, expiryHint)}
            className={cls.input}
          />
          {expiryError ? (
            <p id="doc-expires-error" className="text-xs font-medium text-danger">
              {expiryError}
            </p>
          ) : (
            <p id="doc-expires-hint" className="text-xs text-muted">
              {expiryHint}
            </p>
          )}
        </div>
      ) : null}
      <button type="button" onClick={() => decide("approve")} disabled={pending} className={`${cls.btnPrimary} w-full`}>
        {pending && which === "approve" ? t.common.saving : d.approve}
      </button>
      <div className="flex flex-col gap-1.5 border-t border-line pt-4">
        <label htmlFor="doc-reason" className={cls.label}>
          {d.rejectLabel}
        </label>
        <textarea
          id="doc-reason"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          rows={3}
          maxLength={1000}
          aria-invalid={!!reasonError || undefined}
          aria-describedby={describedBy("doc-reason", reasonError, d.rejectHint)}
          className={`${cls.input} h-auto py-2`}
        />
        {reasonError ? (
          <p id="doc-reason-error" className="text-xs font-medium text-danger">
            {reasonError}
          </p>
        ) : (
          <p id="doc-reason-hint" className="text-xs text-muted">
            {d.rejectHint}
          </p>
        )}
      </div>
      <button type="button" onClick={() => decide("reject")} disabled={pending} className={`${cls.btnDanger} h-10 w-full text-[13px]`}>
        {pending && which === "reject" ? t.common.saving : d.reject}
      </button>
      {other ? (
        <Banner tone="danger">
          <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
          <span>{other}</span>
        </Banner>
      ) : null}
    </div>
  );
}
