"use client";

import { usePathname, useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";

import { supportSummaryAction } from "@/lib/actions/support";
import type { SupportSummary } from "@/lib/api-types-m7";
import { t } from "@/lib/strings";

const EVERY_MS = 20_000;

/**
 * How many wait for an answer. Keeps the support pages fresh too: an open request every time, since the user may have
 * written; a list only when somebody came or went, so that nobody loses their place in it.
 */
export function SupportBadge({ initial }: { initial: SupportSummary | null }) {
  const [shown, setShown] = useState(initial);
  const [summary, setSummary] = useState(initial);
  if (initial !== shown) {
    setShown(initial);
    setSummary(initial);
  }
  const router = useRouter();
  const pathname = usePathname();
  const known = useRef(summary);
  useEffect(() => {
    known.current = summary;
  }, [summary]);

  useEffect(() => {
    const timer = setInterval(async () => {
      if (document.hidden) return;
      const answer = await supportSummaryAction().catch(() => null);
      if (!answer?.ok) return;
      const changed = answer.data.waiting !== known.current?.waiting || answer.data.oldestWaitingSince !== known.current?.oldestWaitingSince;
      setSummary(answer.data);
      if (pathname.startsWith("/support/") || (pathname === "/support" && changed)) router.refresh();
    }, EVERY_MS);
    return () => clearInterval(timer);
  }, [pathname, router]);

  const waiting = summary?.waiting ?? 0;
  if (!waiting) return null;
  return (
    <span className="ml-auto inline-flex min-w-5 items-center justify-center rounded-full bg-amber px-1.5 py-0.5 text-[11px] leading-none font-bold text-ink" aria-label={t.support.waiting(waiting)}>
      {waiting}
    </span>
  );
}
