"use client";

import { AlertCircle, Loader2, Maximize, RotateCcw, RotateCw, ZoomIn, ZoomOut } from "lucide-react";
import { useEffect, useRef, useState, type ReactNode } from "react";

import { cls } from "@/components/ui";
import type { ActionError } from "@/lib/api";
import { t } from "@/lib/strings";

const ZOOMS = [0.5, 0.75, 1, 1.25, 1.5, 2, 2.5, 3];

type Link = { url: string; contentType: string };

/** What people may have uploaded. Anything else is not shown: only these are harmless in an img or a PDF frame. */
const SHOWN = ["image/jpeg", "image/png", "application/pdf"];

/**
 * An uploaded file behind a signed link: driver documents (A02e) and receipts of payments (A08b). The link (5 minutes,
 * audited by the API) is fetched when the stage opens and lives only in this component's state: it is never put in a URL
 * of the console, stored or logged, and there is no "open in new tab". The file stays on the storage origin, in an img or
 * a frame, and never becomes part of this page. Images and PDFs can be zoomed and rotated, since officers read small print.
 */
export function FileStage({
  id,
  load,
  label,
  alt,
}: {
  id: string;
  /** Called once per opening and per "Reopen". Pass a stable function, such as a Server Action. */
  load: (id: string) => Promise<{ ok: true; data: Link } | ActionError>;
  label: string;
  alt: string;
}) {
  const d = t.documents;
  const [view, setView] = useState<Link | null>(null);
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
    load(id).then((res) => {
      if (!live) return;
      if (res.ok) {
        setView(res.data);
        setLoadError(null);
      } else setLoadError(res.message);
    });
    return () => {
      live = false;
    };
  }, [id, load, attempt]);

  function reopen() {
    setView(null);
    setLoadError(null);
    setAttempt((n) => n + 1);
  }

  const scale = ZOOMS[zoom];
  const pdf = view?.contentType === "application/pdf";
  // The file is drawn at `scale` × the stage width inside a box sized to its rotated outline, so scrolling reaches
  // every edge at any zoom and rotation.
  const w = Math.max(160, (stageWidth - 32) * scale);
  const h = w * aspect;
  const turned = rotation % 180 !== 0;
  const box = { width: turned ? h : w, height: turned ? w : h };
  const media = { width: w, height: h, transform: `translate(-50%, -50%) rotate(${rotation}deg)` };

  return (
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
        ) : !SHOWN.includes(view.contentType) ? (
          <div className="flex h-full items-center justify-center text-sm">{d.unsupported}</div>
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
                alt={alt}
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
  );
}

function ToolButton({ label, onClick, disabled, children }: { label: string; onClick: () => void; disabled?: boolean; children: ReactNode }) {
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
