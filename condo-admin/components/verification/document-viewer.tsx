"use client";

import { AlertCircle, Loader2, Maximize, RotateCcw, RotateCw, X, ZoomIn, ZoomOut } from "lucide-react";
import { useEffect, useRef, useState, useTransition } from "react";

import { Modal } from "@/components/modal";
import { describedBy } from "@/components/routes/field";
import { Banner, cls } from "@/components/ui";
import { approveDocumentAction, rejectDocumentAction, viewDocumentAction } from "@/lib/actions/verification";
import type { ActionError } from "@/lib/api";
import { EXPIRY_REQUIRED, type ChecklistItem, type DocumentView } from "@/lib/api-types-m2";
import { formatAddisDateTime, formatDay } from "@/lib/format";
import { DOCUMENT_TYPE_LABEL, t } from "@/lib/strings";

import { problemText } from "./action-dialog";
import { DocumentStatusBadge } from "./badges";

const ZOOMS = [0.5, 0.75, 1, 1.25, 1.5, 2, 2.5, 3];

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
  const [view, setView] = useState<DocumentView | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [zoom, setZoom] = useState(2);
  const [rotation, setRotation] = useState(0);
  // Height / width of the file, for sizing the rotated box (PDFs: A4 portrait until known).
  const [aspect, setAspect] = useState(1.414);
  const stage = useRef<HTMLDivElement>(null);
  const [stageWidth, setStageWidth] = useState(0);

  useEffect(() => {
    const el = stage.current;
    if (!el) return;
    const ro = new ResizeObserver(() => setStageWidth(el.clientWidth));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  // One audited link per opening (and per "Reopen"), never during render.
  useEffect(() => {
    let live = true;
    viewDocumentAction(doc.id).then((res) => {
      if (!live) return;
      if (res.ok) {
        setView(res.data);
        setLoadError(null);
      } else setLoadError(res.message);
    });
    return () => {
      live = false;
    };
  }, [doc.id, attempt]);

  function reopen() {
    setView(null);
    setLoadError(null);
    setAttempt((n) => n + 1);
  }

  const scale = ZOOMS[zoom];
  const pdf = (view?.contentType ?? doc.contentType) === "application/pdf";
  // The file is drawn at `scale` × the stage width inside a box sized to its rotated outline, so scrolling reaches
  // every edge at any zoom and rotation.
  const w = Math.max(160, (stageWidth - 32) * scale);
  const h = w * aspect;
  const turned = rotation % 180 !== 0;
  const box = { width: turned ? h : w, height: turned ? w : h };
  const media = { width: w, height: h, transform: `translate(-50%, -50%) rotate(${rotation}deg)` };

  return (
    <div className="flex h-full flex-col md:flex-row">
      <div className="flex min-h-0 min-w-0 flex-1 flex-col bg-sidebar text-white">
        <div className="flex items-center gap-1 border-b border-white/10 px-3 py-2">
          <ToolButton label={d.zoomOut} onClick={() => setZoom((z) => Math.max(0, z - 1))} disabled={zoom === 0}>
            <ZoomOut size={16} aria-hidden />
          </ToolButton>
          <span className="w-12 text-center text-xs tabular-nums" aria-live="polite">
            {Math.round(scale * 100)}%
          </span>
          <ToolButton label={d.zoomIn} onClick={() => setZoom((z) => Math.min(ZOOMS.length - 1, z + 1))} disabled={zoom === ZOOMS.length - 1}>
            <ZoomIn size={16} aria-hidden />
          </ToolButton>
          <span className="mx-1 h-5 w-px bg-white/15" aria-hidden />
          <ToolButton label={d.rotateLeft} onClick={() => setRotation((r) => (r + 270) % 360)}>
            <RotateCcw size={16} aria-hidden />
          </ToolButton>
          <ToolButton label={d.rotateRight} onClick={() => setRotation((r) => (r + 90) % 360)}>
            <RotateCw size={16} aria-hidden />
          </ToolButton>
          <ToolButton
            label={d.fit}
            onClick={() => {
              setZoom(2);
              setRotation(0);
            }}
          >
            <Maximize size={16} aria-hidden />
          </ToolButton>
          <span className="ml-auto truncate text-xs text-sidebar-muted">{label}</span>
        </div>
        <div ref={stage} className="relative min-h-80 flex-1 overflow-auto p-4" data-testid="doc-stage">
          {loadError ? (
            <div className="flex h-full flex-col items-center justify-center gap-3 text-center text-sm">
              <AlertCircle size={22} aria-hidden />
              <p>{loadError}</p>
              <button type="button" onClick={reopen} className={cls.btnSecondary}>
                {d.reopen}
              </button>
            </div>
          ) : !view ? (
            <div className="flex h-full items-center justify-center gap-2 text-sm text-sidebar-muted">
              <Loader2 size={18} className="animate-spin" aria-hidden />
              {d.opening}
            </div>
          ) : (
            <div className="relative mx-auto" style={box} data-zoom={scale} data-rotation={rotation}>
              {pdf ? (
                <iframe
                  src={view.url}
                  title={`${label} · ${d.pdfTitle}`}
                  referrerPolicy="no-referrer"
                  className="absolute top-1/2 left-1/2 rounded bg-white"
                  style={media}
                />
              ) : (
                // A signed, short-lived URL from object storage: next/image would proxy and cache it, so a plain img.
                // eslint-disable-next-line @next/next/no-img-element
                <img
                  src={view.url}
                  alt={`${label}, ${driverName}`}
                  referrerPolicy="no-referrer"
                  onLoad={(e) => {
                    const img = e.currentTarget;
                    if (img.naturalWidth) setAspect(img.naturalHeight / img.naturalWidth);
                  }}
                  onError={() => setLoadError(d.linkExpired)}
                  className="absolute top-1/2 left-1/2 max-w-none rounded"
                  style={media}
                />
              )}
            </div>
          )}
        </div>
        <p className="border-t border-white/10 px-3 py-2 text-[11px] text-sidebar-muted">{d.signedNote}</p>
      </div>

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

function ToolButton({ label, onClick, disabled, children }: { label: string; onClick: () => void; disabled?: boolean; children: React.ReactNode }) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      title={label}
      className="inline-flex size-8 items-center justify-center rounded-md text-sidebar-text hover:bg-white/10 hover:text-white focus-visible:outline-2 focus-visible:outline-amber disabled:opacity-30"
    >
      {children}
      <span className="sr-only">{label}</span>
    </button>
  );
}
