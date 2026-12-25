"use client";

import { useEffect, useRef, type ReactNode } from "react";

/**
 * Native modal <dialog> driven by `open`. Its content is mounted only while open, so nothing typed or shown in it
 * (reasons, signed document links, temporary passwords) outlives the dialog. Escape and the close button call
 * `onClose`.
 */
export function Modal({
  open,
  onClose,
  labelledBy,
  children,
  className = "w-[min(32.5rem,calc(100vw-2rem))] p-6",
}: {
  open: boolean;
  onClose: () => void;
  labelledBy: string;
  children: ReactNode;
  className?: string;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    if (!open && d.open) d.close();
  }, [open]);
  return (
    <dialog
      ref={ref}
      aria-labelledby={labelledBy}
      // React lets the close event of a dialog opened from this one bubble up to here.
      onClose={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
      className={`m-auto max-h-[calc(100vh-2rem)] rounded-card bg-white text-ink shadow-card backdrop:bg-sidebar/55 ${className}`}
    >
      {open ? children : null}
    </dialog>
  );
}
