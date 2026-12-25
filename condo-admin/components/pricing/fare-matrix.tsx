"use client";

import { useRef, type KeyboardEvent, type ReactNode } from "react";

import { pairKey, sectionsOf, type RouteStop } from "@/lib/pricing";
import { t } from "@/lib/strings";

const f = t.pricing.fares;

export type Cell = { content: ReactNode; changed: boolean };

/**
 * Pickup stops down, drop-off stops across (A03b). The header row and the pickup column stay in view while a long
 * route scrolls both ways; the scroll padding keeps a focused fare clear of them.
 *
 * Inputs marked `data-fare` form a grid for the keyboard: Enter and the vertical arrows move within a column, the
 * horizontal arrows leave a fare from its edge, Tab works as everywhere.
 */
export function FareMatrix({ label, stops, cell }: { label: string; stops: RouteStop[]; cell: (key: string, from: RouteStop, to: RouteStop) => Cell }) {
  const box = useRef<HTMLDivElement>(null);
  const sections = sectionsOf(stops);
  const allowed = new Set(sections.map((s) => s.key));
  const ordered = stops.toSorted((a, b) => a.seq - b.seq);
  const rows = ordered.filter((s) => sections.some((x) => x.from.placeId === s.placeId));
  const cols = ordered.filter((s) => sections.some((x) => x.to.placeId === s.placeId));

  function onKeyDown(e: KeyboardEvent<HTMLDivElement>) {
    const input = e.target as HTMLInputElement;
    if (!(input instanceof HTMLInputElement) || !input.dataset.fare || e.altKey || e.ctrlKey || e.metaKey || e.nativeEvent.isComposing) return;
    const all = input.selectionStart === 0 && input.selectionEnd === input.value.length;
    const atStart = input.selectionStart === 0 && input.selectionEnd === 0;
    const atEnd = input.selectionStart === input.value.length;
    let dr = 0;
    let dc = 0;
    if (e.key === "Enter") dr = e.shiftKey ? -1 : 1;
    else if (e.shiftKey) return;
    else if (e.key === "ArrowDown") dr = 1;
    else if (e.key === "ArrowUp") dr = -1;
    else if (e.key === "ArrowRight" && (all || atEnd)) dc = 1;
    else if (e.key === "ArrowLeft" && (all || atStart)) dc = -1;
    else return;
    e.preventDefault();
    const [row, col] = input.dataset.fare.split(":").map(Number);
    // Skip the holes of the triangle until the next fare in that direction.
    for (let r = row + dr, c = col + dc; r >= 0 && r < rows.length && c >= 0 && c < cols.length; r += dr, c += dc) {
      const next = box.current?.querySelector<HTMLInputElement>(`input[data-fare="${r}:${c}"]`);
      if (next) return next.focus();
    }
  }

  return (
    <div
      ref={box}
      role="region"
      aria-label={label}
      tabIndex={0}
      onKeyDown={onKeyDown}
      className="relative max-h-[70vh] scroll-pt-14 scroll-pl-44 overflow-auto rounded-control border border-line focus-visible:outline-2 focus-visible:outline-teal"
    >
      <table className="w-full border-separate border-spacing-0 text-left text-[13px]">
        <thead>
          <tr>
            <th scope="col" className="sticky top-0 left-0 z-20 w-40 min-w-40 border-r border-line bg-canvas px-3 py-2.5 text-xs font-medium text-muted">
              {f.corner}
            </th>
            {cols.map((c) => (
              <th key={c.placeId} scope="col" className="sticky top-0 z-10 w-36 min-w-36 bg-canvas px-3 py-2.5 align-bottom text-xs font-semibold text-ink">
                {c.seq}. {c.nameEn}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.placeId}>
              <th scope="row" className="sticky left-0 z-10 w-40 min-w-40 border-t border-r border-line bg-canvas px-3 py-2.5 text-xs font-semibold text-ink">
                {r.seq}. {r.nameEn}
              </th>
              {cols.map((c) => {
                const key = pairKey(r.placeId, c.placeId);
                if (!allowed.has(key))
                  return (
                    <td key={c.placeId} className="border-t border-line bg-canvas/60">
                      <span className="sr-only">{f.notPossible}</span>
                    </td>
                  );
                const x = cell(key, r, c);
                return (
                  <td key={c.placeId} data-cell={key} className={`border-t border-line px-3 py-2 align-top ${x.changed ? "bg-teal-bg" : "bg-white"}`}>
                    {x.content}
                  </td>
                );
              })}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** Row and column of each section, for the inputs' `data-fare`. Same order as the table. */
export function matrixPositions(stops: RouteStop[]): Map<string, string> {
  const sections = sectionsOf(stops);
  const index = (ids: Set<string>) => new Map(stops.toSorted((a, b) => a.seq - b.seq).filter((s) => ids.has(s.placeId)).map((s, i) => [s.placeId, i]));
  const rows = index(new Set(sections.map((s) => s.from.placeId)));
  const cols = index(new Set(sections.map((s) => s.to.placeId)));
  return new Map(sections.map((s) => [s.key, `${rows.get(s.from.placeId)}:${cols.get(s.to.placeId)}`]));
}
