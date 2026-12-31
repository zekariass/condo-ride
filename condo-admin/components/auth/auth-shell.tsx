import type { ReactNode } from "react";

import { BrandMark } from "@/components/brand-mark";
import { t } from "@/lib/strings";

/** A00a–A00d shell (Figma 43:12, 43:41, 43:366, 64:620): one centred card on the canvas, no sidebar. */
export function AuthShell({ children }: { children: ReactNode }) {
  return (
    <div className="flex min-h-screen flex-col items-center justify-center gap-5 px-4 py-10">
      <div className="w-full max-w-110 rounded-card border border-line bg-white p-8 shadow-card">
        <div className="mb-5 flex items-center gap-2.5">
          <BrandMark />
          <span className="flex flex-col leading-tight">
            <span className="text-base font-semibold">{t.auth.brand}</span>
            <span className="text-[11px] text-muted">{t.auth.brandSub}</span>
          </span>
        </div>
        {children}
      </div>
      <p className="text-center text-xs text-muted">{t.auth.footer}</p>
    </div>
  );
}
