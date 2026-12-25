"use client";

import { AlertTriangle, KeyRound } from "lucide-react";

import { CopyButton } from "@/components/auth/copy-button";
import { Modal } from "@/components/modal";
import { Banner, cls } from "@/components/ui";
import { t } from "@/lib/strings";

/**
 * A06b · temporary password, shown once (Figma 65:77). The password lives only in the caller's state while this
 * is open: closing the dialog drops it, and it is never put in a URL, cookie, log or cache.
 */
export function TempPasswordDialog({ shown, onDone }: { shown: { name: string; password: string; reset: boolean } | null; onDone: () => void }) {
  const p = t.staffAdmin.temp;
  return (
    <Modal open={!!shown} onClose={onDone} labelledBy="temp-password-title">
      {shown ? (
        <div className="flex flex-col gap-4">
          <div className="flex items-center gap-3">
            <span className="flex size-9 items-center justify-center rounded-control bg-teal-bg text-teal">
              <KeyRound size={20} aria-hidden />
            </span>
            <h2 id="temp-password-title" className="text-base font-bold">
              {p.title(shown.name)}
            </h2>
          </div>
          <Banner tone="warning">
            <AlertTriangle size={18} className="mt-px shrink-0" aria-hidden />
            <span className="flex flex-col gap-0.5">
              <span className="font-semibold">{p.shownOnce}</span>
              <span className="font-normal text-ink">{p.shownOnceBody(shown.name)}</span>
            </span>
          </Banner>
          <div className="flex items-center gap-2 rounded-control border border-line bg-canvas px-3 py-2.5">
            <output aria-label={p.title(shown.name)} data-testid="temp-password" className="flex-1 font-mono text-lg font-semibold tracking-wider break-all select-all">
              {shown.password}
            </output>
            <CopyButton value={shown.password} />
          </div>
          <p className="text-[13px]">
            {p.body(shown.name)}
            {shown.reset ? ` ${p.resetBody}` : ""}
          </p>
          <div className="flex justify-end">
            <button type="button" onClick={onDone} className={cls.btnPrimary}>
              {p.done}
            </button>
          </div>
        </div>
      ) : null}
    </Modal>
  );
}
