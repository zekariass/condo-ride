"use client";

import { Siren, WifiOff } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useSyncExternalStore } from "react";

import { incidentSummaryAction } from "@/lib/actions/safety";
import type { IncidentSummary } from "@/lib/api-types-m7";
import { formatAddisTime } from "@/lib/format";
import { alarm } from "@/lib/safety";
import { t } from "@/lib/strings";

const EVERY_MS = 10_000;
const s = t.safety.alarm;

/** Shared by the bar and the number in the sidebar. */
type Known = { summary: IncidentSummary | null; failures: number };
const NOTHING: Known = { summary: null, failures: 0 };
let known = NOTHING;
const listeners = new Set<() => void>();
const now = () => known;
function learn(next: Known) {
  known = next;
  listeners.forEach((listener) => listener());
}
function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => void listeners.delete(listener);
}
const useKnown = () => useSyncExternalStore(subscribe, now, () => NOTHING);

/**
 * Red bar on every page while somebody has called for help and nobody has taken it (Figma 100:77). It goes on asking in a
 * hidden tab, and then says so in the tab's title: that is where the console is while people do something else.
 */
export function AlarmBar({ initial }: { initial: IncidentSummary | null }) {
  const { summary, failures } = useKnown();
  const router = useRouter();
  const pathname = usePathname();
  const inSafety = pathname === "/safety" || pathname.startsWith("/safety/");

  useEffect(() => {
    if (initial) learn({ summary: initial, failures: 0 });
  }, [initial]);

  useEffect(() => {
    let left = false;
    let timer: ReturnType<typeof setTimeout>;
    const ask = async () => {
      const answer = await incidentSummaryAction().catch(() => null);
      if (left) return;
      learn(answer?.ok ? { summary: answer.data, failures: 0 } : { ...known, failures: known.failures + 1 });
      timer = setTimeout(ask, EVERY_MS);
    };
    timer = setTimeout(ask, EVERY_MS);
    return () => {
      left = true;
      clearTimeout(timer);
    };
  }, []);

  // The safety pages show what has changed without a reload; every ten seconds, as long as they can be seen.
  useEffect(() => {
    if (!inSafety) return;
    const timer = setInterval(() => {
      if (!document.hidden) router.refresh();
    }, EVERY_MS);
    return () => clearInterval(timer);
  }, [inSafety, router]);

  const state = alarm(summary, failures);
  const open = summary?.open ?? 0;
  useEffect(() => {
    if (state !== "waiting") return;
    const mark = `(${open}) ${s.title(open)} · `;
    const show = () => {
      if (!document.title.startsWith(mark)) document.title = mark + document.title;
    };
    show();
    // Another page sets its own title.
    const timer = setInterval(show, 1000);
    return () => {
      clearInterval(timer);
      if (document.title.startsWith(mark)) document.title = document.title.slice(mark.length);
    };
  }, [state, open]);

  if (!state) return null;
  if (state === "blind") {
    return (
      <div role="alert" className="mb-5 flex items-center gap-3 rounded-card bg-amber-light px-4.5 py-3.5 text-[13px] text-amber-dark">
        <WifiOff size={20} className="shrink-0" aria-hidden />
        <span className="flex flex-col">
          <span className="text-sm font-bold">{s.blindTitle}</span>
          {s.blindBody}
        </span>
      </div>
    );
  }
  return (
    <div role="alert" className="mb-5 flex items-center gap-4 rounded-card bg-danger px-4.5 py-3.5 text-[13px] text-white">
      <Siren size={22} className="shrink-0" aria-hidden />
      <span className="flex flex-1 flex-col">
        <span className="text-[15px] font-bold">{s.title(open)}</span>
        {summary?.oldestOpenAt ? s.since(formatAddisTime(summary.oldestOpenAt)) : null}
      </span>
      <Link href="/safety" className="inline-flex h-9 items-center rounded-control bg-white px-3.5 font-semibold text-danger focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white">
        {s.open}
      </Link>
    </div>
  );
}

/** Beside "Safety" in the sidebar. */
export function AlarmBadge() {
  const open = useKnown().summary?.open ?? 0;
  if (!open) return null;
  return (
    <span className="ml-auto inline-flex min-w-5 items-center justify-center rounded-full bg-danger px-1.5 py-0.5 text-[11px] leading-none font-bold text-white" aria-label={s.title(open)}>
      {open}
    </span>
  );
}
