"use client";

import { Check, Copy } from "lucide-react";
import { useState } from "react";

import { cls } from "@/components/ui";
import { t } from "@/lib/strings";

export function CopyButton({ value }: { value: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <button
      type="button"
      className={`${cls.btnSecondary} shrink-0`}
      onClick={async () => {
        try {
          await navigator.clipboard.writeText(value);
          setCopied(true);
          setTimeout(() => setCopied(false), 2000);
        } catch {
          // Clipboard blocked (insecure origin or permissions): the key stays selectable as text.
        }
      }}
    >
      {copied ? <Check size={14} aria-hidden /> : <Copy size={14} aria-hidden />}
      <span aria-live="polite">{copied ? t.auth.enrol.copied : t.auth.enrol.copy}</span>
    </button>
  );
}
