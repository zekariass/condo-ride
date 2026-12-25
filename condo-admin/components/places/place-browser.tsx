"use client";

import { Loader2, MapPin, Search } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useRef, useState, useTransition } from "react";

import { Card, cls, EmptyState, ErrorState } from "@/components/ui";
import { listPlacesAction, type PlaceFilters } from "@/lib/actions/places";
import type { Place, PlacePage, PlaceStatus, PlaceType } from "@/lib/api-types";
import { PLACE_STATUS_LABEL, PLACE_TYPE_LABEL, t } from "@/lib/strings";

import { PickupBadge, pickupState, PlaceStatusBadge, PlaceTypeBadge } from "./place-badges";
import { PlacesMap } from "./places-map";

type Props = {
  filters: PlaceFilters;
  initial: PlacePage | null;
  error: string | null;
  communities: { id: string; name: string }[];
};

const PIN_BG = { pickup: "bg-teal-bg text-teal", check: "bg-amber-light text-amber-dark", dropoff: "bg-canvas text-muted" } as const;

function toQuery(f: PlaceFilters) {
  const p = new URLSearchParams();
  if (f.query?.trim()) p.set("query", f.query.trim());
  if (f.type) p.set("type", f.type);
  if (f.communityId) p.set("communityId", f.communityId);
  if (f.status) p.set("status", f.status);
  return p.toString();
}

/**
 * A04 list + map (Figma A04). Filters live in the URL so a reload or a shared link keeps them; the server renders
 * the first page and "Load more" follows `nextCursor`. A new first page (new filters) replaces the loaded list;
 * the component stays mounted so the search box keeps focus while typing.
 */
export function PlaceBrowser({ filters, initial, error, communities }: Props) {
  const router = useRouter();
  const pathname = usePathname();
  const [navigating, startNav] = useTransition();
  const [query, setQuery] = useState(filters.query ?? "");
  const [items, setItems] = useState<Place[]>(initial?.items ?? []);
  const [cursor, setCursor] = useState<string | undefined>(initial?.nextCursor || undefined);
  const [moreError, setMoreError] = useState<string | null>(null);
  const [loadingMore, startMore] = useTransition();
  const [shown, setShown] = useState(initial);
  // Set by "Clear filters", so the debounced search does not re-apply the old filters afterwards.
  const skipSearch = useRef(false);
  const p = t.places;

  if (initial !== shown) {
    setShown(initial);
    setItems(initial?.items ?? []);
    setCursor(initial?.nextCursor || undefined);
    setMoreError(null);
  }

  function apply(next: PlaceFilters) {
    const qs = toQuery(next);
    startNav(() => router.replace(qs ? `${pathname}?${qs}` : pathname, { scroll: false }));
  }

  // Debounced search: English, Amharic and transliterated names and aliases are all matched by the API.
  useEffect(() => {
    if (skipSearch.current) {
      skipSearch.current = false;
      return;
    }
    if (query.trim() === (filters.query ?? "").trim()) return;
    const timer = setTimeout(() => apply({ ...filters, query }), 300);
    return () => clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only the typed query should trigger this.
  }, [query]);

  function loadMore() {
    if (!cursor) return;
    startMore(async () => {
      const res = await listPlacesAction(filters, cursor);
      if (!res.ok) return setMoreError(res.message);
      setMoreError(null);
      setItems((prev) => [...prev, ...res.data.items.filter((x) => !prev.some((y) => y.id === x.id))]);
      setCursor(res.data.nextCursor || undefined);
    });
  }

  const filtered = !!(filters.query || filters.type || filters.communityId || filters.status);
  const communityName = (id?: string | null) => communities.find((c) => c.id === id)?.name;

  return (
    // On wide screens the row fits the viewport: the list scrolls inside its card and the map fills the rest.
    <div className="flex flex-col gap-4 xl:h-[calc(100vh-9.5rem)] xl:min-h-140 xl:flex-row xl:items-stretch">
      <Card className="flex w-full shrink-0 flex-col gap-2.5 p-3 xl:w-105 xl:overflow-hidden">
        <div className="relative">
          <label htmlFor="place-query" className="sr-only">
            {p.search}
          </label>
          <Search size={16} className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-muted" aria-hidden />
          <input
            id="place-query"
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder={p.searchPlaceholder}
            maxLength={100}
            autoComplete="off"
            className={`${cls.input} pl-9`}
          />
          {navigating ? <Loader2 size={16} className="absolute top-1/2 right-3 -translate-y-1/2 animate-spin text-muted" aria-label={t.common.loading} /> : null}
        </div>
        <div className="flex flex-wrap gap-2">
          <Select label={p.filters.type} value={filters.type ?? ""} onChange={(v) => apply({ ...filters, query, type: (v || undefined) as PlaceType | undefined })}>
            <option value="">{p.filters.allTypes}</option>
            {(Object.keys(PLACE_TYPE_LABEL) as PlaceType[]).map((k) => (
              <option key={k} value={k}>
                {PLACE_TYPE_LABEL[k]}
              </option>
            ))}
          </Select>
          <Select label={p.filters.community} value={filters.communityId ?? ""} onChange={(v) => apply({ ...filters, query, communityId: v || undefined })}>
            <option value="">{p.filters.allCommunities}</option>
            {communities.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </Select>
          <Select label={p.filters.status} value={filters.status ?? ""} onChange={(v) => apply({ ...filters, query, status: (v || undefined) as PlaceStatus | undefined })}>
            <option value="">{p.filters.allStatuses}</option>
            {(Object.keys(PLACE_STATUS_LABEL) as PlaceStatus[]).map((k) => (
              <option key={k} value={k}>
                {PLACE_STATUS_LABEL[k]}
              </option>
            ))}
          </Select>
          {filtered ? (
            <button type="button" onClick={() => {
                skipSearch.current = !!query;
                setQuery("");
                apply({});
              }} className="text-xs font-semibold text-teal hover:text-teal-dark">
              {p.filters.clear}
            </button>
          ) : null}
        </div>

        {error ? (
          <ErrorState message={error} action={<button type="button" onClick={() => router.refresh()} className={cls.btnSecondary}>{t.common.retry}</button>} />
        ) : items.length === 0 ? (
          <EmptyState
            icon={<MapPin size={20} aria-hidden />}
            message={filtered ? p.emptyFiltered : p.empty}
            action={
              filtered ? undefined : (
                <Link href="/places/new" className={cls.btnPrimary}>
                  {p.newPlace}
                </Link>
              )
            }
          />
        ) : (
          <>
            <p className="px-1 text-[11px] text-muted" aria-live="polite">
              {p.showing(items.length, !!cursor)}
            </p>
            <ul className={`-mx-1 flex min-h-0 flex-col gap-0.5 px-1 xl:flex-1 xl:overflow-y-auto ${navigating ? "opacity-60" : ""}`} aria-label={p.title}>
              {items.map((pl) => {
                const state = pickupState(pl);
                const community = communityName(pl.communityId);
                return (
                  <li key={pl.id}>
                    <Link href={`/places/${encodeURIComponent(pl.id)}`} className="flex items-center gap-2.5 rounded-control p-2.5 hover:bg-canvas focus-visible:bg-teal-bg focus-visible:outline-none">
                      <span className={`flex size-8 shrink-0 items-center justify-center rounded-lg ${PIN_BG[state]}`}>
                        <MapPin size={16} aria-hidden />
                      </span>
                      <span className="flex min-w-0 flex-1 flex-col">
                        <span className="truncate text-[13px] font-semibold text-ink">{pl.nameEn}</span>
                        <span className="truncate text-[11px] text-muted">
                          <span lang="am">{pl.nameAm}</span>
                          {community ? ` · ${community}` : ""}
                        </span>
                      </span>
                      <span className="flex shrink-0 flex-wrap justify-end gap-1">
                        <PlaceTypeBadge type={pl.type} />
                        {pl.status === "ACTIVE" ? <PickupBadge place={pl} /> : <PlaceStatusBadge status={pl.status} />}
                      </span>
                    </Link>
                  </li>
                );
              })}
            </ul>
            {moreError ? <p className="px-1 text-xs text-danger">{moreError}</p> : null}
            {cursor ? (
              <button type="button" onClick={loadMore} disabled={loadingMore} className={`${cls.btnSecondary} h-10 text-[13px]`}>
                {loadingMore ? p.loadingMore : p.loadMore}
              </button>
            ) : null}
          </>
        )}
      </Card>

      <Card className="flex min-w-0 flex-1 flex-col gap-2.5 p-3">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
          <h2 className="flex-1 text-[15px] font-bold">{p.map.title(items.length)}</h2>
          <Legend className="bg-teal" label={p.map.legendPickup} />
          <Legend className="bg-amber" label={p.map.legendCheck} />
          <Legend className="bg-muted" label={p.map.legendDropoff} />
        </div>
        <PlacesMap places={items} className="h-130 xl:h-auto xl:min-h-0 xl:flex-1" />
        <p className="text-xs text-muted">{p.map.hint}</p>
      </Card>
    </div>
  );
}

function Legend({ className, label }: { className: string; label: string }) {
  return (
    <span className="inline-flex items-center gap-1.5 text-[11px] font-medium text-muted">
      <span className={`size-2 rounded-full ${className}`} aria-hidden />
      {label}
    </span>
  );
}

function Select({ label, value, onChange, children }: { label: string; value: string; onChange: (v: string) => void; children: React.ReactNode }) {
  return (
    <label className="flex items-center">
      <span className="sr-only">{label}</span>
      <select value={value} onChange={(e) => onChange(e.target.value)} className={`${cls.input} h-8.5 w-auto pr-8 text-xs`}>
        {children}
      </select>
    </label>
  );
}
