"use client";

import { ExternalLink, Loader2, MapPin, Search } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";

import { cls } from "@/components/ui";
import { searchPlacesAction } from "@/lib/actions/routes";
import type { Place } from "@/lib/api-types";
import { t } from "@/lib/strings";

const TYPE_LABEL: Record<Place["type"], string> = { HUB: "Hub", LANDMARK: "Landmark", DESTINATION: "Destination", STOP: "Stop" };

type Result = { query: string; items: Place[]; error: string | null };

/** "Add stop": search registered places (GET /admin/v1/places?query=) and pick one. Keyboard: ↑ ↓ Enter Esc. */
export function PlaceSearch({ onPick, existing, disabled }: { onPick: (p: Place) => void; existing: Set<string>; disabled?: boolean }) {
  const id = useId();
  const [query, setQuery] = useState("");
  const [result, setResult] = useState<Result | null>(null);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const seq = useRef(0);

  const q = query.trim();
  const loading = q.length >= 2 && result?.query !== q;
  const items = q.length >= 2 && result?.query === q ? result.items : [];

  useEffect(() => {
    if (q.length < 2) return;
    const n = ++seq.current;
    const timer = setTimeout(async () => {
      const res = await searchPlacesAction(q);
      if (n !== seq.current) return;
      setResult(res.ok ? { query: q, items: res.data, error: null } : { query: q, items: [], error: res.message });
      setActive(0);
    }, 250);
    return () => clearTimeout(timer);
  }, [q]);

  function pick(p: Place) {
    if (existing.has(p.id)) return;
    onPick(p);
    setQuery("");
    setOpen(false);
  }

  const listId = `${id}-list`;
  const showList = open && q.length >= 2;

  return (
    <div className="relative">
      <label htmlFor={id} className="sr-only">
        {t.routes.stops.add}
      </label>
      <div className="relative">
        <Search size={16} className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-muted" aria-hidden />
        <input
          id={id}
          role="combobox"
          aria-expanded={showList}
          aria-controls={listId}
          aria-autocomplete="list"
          aria-activedescendant={showList && items[active] ? `${listId}-${items[active].id}` : undefined}
          value={query}
          disabled={disabled}
          placeholder={t.routes.stops.searchPlaceholder}
          autoComplete="off"
          onChange={(e) => {
            setQuery(e.target.value);
            setOpen(true);
          }}
          onFocus={() => setOpen(true)}
          onBlur={() => setTimeout(() => setOpen(false), 150)}
          onKeyDown={(e) => {
            if (e.key === "ArrowDown") {
              e.preventDefault();
              setActive((a) => Math.min(a + 1, items.length - 1));
            } else if (e.key === "ArrowUp") {
              e.preventDefault();
              setActive((a) => Math.max(a - 1, 0));
            } else if (e.key === "Enter") {
              e.preventDefault();
              if (items[active]) pick(items[active]);
            } else if (e.key === "Escape") {
              setOpen(false);
            }
          }}
          className={`${cls.input} pl-9`}
        />
        {loading ? <Loader2 size={16} className="absolute top-1/2 right-3 -translate-y-1/2 animate-spin text-muted" aria-label={t.routes.stops.searching} /> : null}
      </div>
      {showList ? (
        <ul id={listId} role="listbox" className="absolute z-20 mt-1 max-h-72 w-full overflow-y-auto rounded-control border border-line bg-white p-1 shadow-card">
          {loading && items.length === 0 ? <li className="px-3 py-2 text-xs text-muted">{t.routes.stops.searching}</li> : null}
          {!loading && result?.error ? <li className="px-3 py-2 text-xs text-danger">{result.error}</li> : null}
          {!loading && !result?.error && items.length === 0 ? (
            <li className="flex flex-col gap-1.5 px-3 py-2">
              <span className="text-xs text-muted">{t.routes.stops.noResults}</span>
              {/* A new tab, so the unsaved stops in this editor are kept. */}
              <a
                href={`/places/new?name=${encodeURIComponent(q)}`}
                target="_blank"
                rel="noopener"
                onMouseDown={(e) => e.preventDefault()}
                className="inline-flex items-center gap-1 self-start text-[13px] font-semibold text-teal hover:text-teal-dark"
              >
                {t.places.noMatchCreate}
                <ExternalLink size={13} aria-hidden />
                <span className="sr-only">(opens in a new tab)</span>
              </a>
              <span className="text-[11px] text-muted">{t.places.noMatchHint}</span>
            </li>
          ) : null}
          {items.map((p, i) => {
            const added = existing.has(p.id);
            return (
              <li
                key={p.id}
                id={`${listId}-${p.id}`}
                role="option"
                aria-selected={i === active}
                aria-disabled={added || undefined}
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => pick(p)}
                onMouseEnter={() => setActive(i)}
                className={`flex cursor-pointer items-center gap-2.5 rounded-lg px-2.5 py-2 ${i === active ? "bg-teal-bg" : ""} ${added ? "cursor-not-allowed opacity-50" : ""}`}
              >
                <MapPin size={16} className="shrink-0 text-teal" aria-hidden />
                <span className="flex min-w-0 flex-1 flex-col">
                  <span className="truncate text-[13px] font-semibold text-ink">{p.nameEn}</span>
                  <span className="truncate text-[11px] text-muted" lang="am">
                    {p.nameAm}
                  </span>
                </span>
                <span className="shrink-0 text-[11px] text-muted">{added ? t.routes.stops.alreadyAdded : TYPE_LABEL[p.type]}</span>
              </li>
            );
          })}
        </ul>
      ) : null}
    </div>
  );
}
