"use client";

import { Loader2, Search } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState, useTransition } from "react";

import { cls } from "@/components/ui";
import type { ActionError } from "@/lib/api";
import { t } from "@/lib/strings";

export type Page<T> = { items: T[]; nextCursor?: string | null };

/**
 * First page from the server, "Load more" through a Server Action. A new first page (new tab or search) replaces
 * what was loaded; the component stays mounted so the search box keeps focus.
 */
export function usePaged<T extends { id: string }>(initial: Page<T> | null, more: (cursor: string) => Promise<{ ok: true; data: Page<T> } | ActionError>) {
  const [shown, setShown] = useState(initial);
  const [items, setItems] = useState<T[]>(initial?.items ?? []);
  const [cursor, setCursor] = useState<string | undefined>(initial?.nextCursor || undefined);
  const [error, setError] = useState<string | null>(null);
  const [loading, start] = useTransition();

  if (initial !== shown) {
    setShown(initial);
    setItems(initial?.items ?? []);
    setCursor(initial?.nextCursor || undefined);
    setError(null);
  }

  function loadMore() {
    if (!cursor) return;
    start(async () => {
      const res = await more(cursor);
      if (!res.ok) return setError(res.message);
      setError(null);
      setItems((prev) => [...prev, ...res.data.items.filter((x) => !prev.some((y) => y.id === x.id))]);
      setCursor(res.data.nextCursor || undefined);
    });
  }

  return { items, hasMore: !!cursor, loadMore, loading, error };
}

/** Search box that writes `?query=` to the URL after a pause, keeping the other parameters. */
export function SearchBox({ id, label, value, params }: { id: string; label: string; value: string; params: Record<string, string | undefined> }) {
  const router = useRouter();
  const pathname = usePathname();
  const [query, setQuery] = useState(value);
  const [navigating, startNav] = useTransition();

  useEffect(() => {
    if (query.trim() === value.trim()) return;
    const timer = setTimeout(() => {
      const qs = new URLSearchParams();
      for (const [k, v] of Object.entries({ ...params, query: query.trim() || undefined })) if (v) qs.set(k, v);
      const s = qs.toString();
      startNav(() => router.replace(s ? `${pathname}?${s}` : pathname, { scroll: false }));
    }, 300);
    return () => clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only the typed query should trigger this.
  }, [query]);

  return (
    <div className="relative w-full max-w-90">
      <label htmlFor={id} className="sr-only">
        {label}
      </label>
      <Search size={16} className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-muted" aria-hidden />
      <input
        id={id}
        type="search"
        value={query}
        onChange={(e) => setQuery(e.target.value)}
        placeholder={label}
        maxLength={100}
        autoComplete="off"
        className={`${cls.input} pl-9`}
      />
      {navigating ? <Loader2 size={16} className="absolute top-1/2 right-3 -translate-y-1/2 animate-spin text-muted" aria-label={t.common.loading} /> : null}
    </div>
  );
}

export type Tab = { value: string; label: string; count?: number };

/** Status pills as links, so a reload or a shared link keeps the tab. */
export function StatusTabs({ label, tabs, current, href }: { label: string; tabs: Tab[]; current: string; href: (value: string) => string }) {
  return (
    <nav aria-label={label} className="flex flex-wrap gap-1.5">
      {tabs.map((tab) => {
        const active = tab.value === current;
        return (
          <Link
            key={tab.value}
            href={href(tab.value)}
            scroll={false}
            aria-current={active ? "page" : undefined}
            className={`inline-flex h-8 items-center gap-1.5 rounded-full border px-3 text-xs font-semibold transition-colors ${
              active ? "border-teal bg-teal text-white" : "border-line bg-white text-ink hover:bg-canvas"
            }`}
          >
            {tab.label}
            {tab.count != null ? (
              <span className={`rounded-full px-1.5 py-0.5 text-[10px] leading-none ${active ? "bg-white/20 text-white" : "bg-canvas text-muted"}`}>{tab.count}</span>
            ) : null}
          </Link>
        );
      })}
    </nav>
  );
}

export function LoadMore({ shown, label, hasMore, loading, error, onMore }: { shown: string; label: string; hasMore: boolean; loading: boolean; error: string | null; onMore: () => void }) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-3 border-t border-line px-4 py-3 text-xs text-muted">
      <span aria-live="polite">{shown}</span>
      {error ? <span className="text-danger">{error}</span> : null}
      {hasMore ? (
        <button type="button" onClick={onMore} disabled={loading} className={cls.btnSecondary}>
          {loading ? <Loader2 size={14} className="animate-spin" aria-hidden /> : null}
          {loading ? t.drivers.loadingMore : label}
        </button>
      ) : null}
    </div>
  );
}
