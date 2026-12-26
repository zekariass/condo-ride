"use client";

import { useState, type ReactNode } from "react";

import { axis } from "@/lib/reports";

/** `low` stands at the bottom in teal; `high`, when there is one, on top of it in grey. */
export type Bar = { key: string; low: number; high?: number; tick?: string; title: string; lines: string[] };

/**
 * Upright bars with a tooltip for each of them. What they say is also in the table that the caller puts below, so the
 * bars themselves are hidden from assistive tech.
 */
export function Bars({ bars, bands = [], bandLabel, height }: { bars: Bar[]; bands?: { start: number; length: number }[]; bandLabel?: string; height: number }) {
  const [over, setOver] = useState<number | null>(null);
  const ticks = axis(Math.max(...bars.map((b) => b.low + (b.high ?? 0)), 0));
  const top = ticks.at(-1)!;
  const share = (n: number) => `${(n / top) * 100}%`;
  const tip = over === null ? null : bars[over];
  return (
    <div className="flex gap-2" aria-hidden>
      <div className="relative w-8 shrink-0 text-right text-[11px] text-muted tabular-nums" style={{ height }}>
        {ticks.map((n) => (
          <span key={n} className="absolute right-0 translate-y-1/2 leading-none" style={{ bottom: share(n) }}>
            {n}
          </span>
        ))}
      </div>
      <div className="flex min-w-0 flex-1 flex-col gap-1.5">
        <div className="relative" style={{ height }} onMouseLeave={() => setOver(null)}>
          {bands.map(({ start, length }) => (
            <div key={start} className="absolute inset-y-0 rounded-t-md bg-amber-light/60" style={{ left: `${(start / bars.length) * 100}%`, width: `${(length / bars.length) * 100}%` }}>
              <span className="absolute -top-4 left-0 text-[11px] font-medium text-amber-dark">{bandLabel}</span>
            </div>
          ))}
          {ticks.map((n) => (
            <div key={n} className="absolute inset-x-0 h-px bg-line" style={{ bottom: share(n) }} />
          ))}
          <div className="absolute inset-0 flex">
            {bars.map((b, i) => (
              <div key={b.key} data-bar={b.key} onMouseEnter={() => setOver(i)} className={`flex h-full min-w-0 flex-1 flex-col items-center justify-end gap-0.5 px-px ${over === i ? "bg-ink/5" : ""}`}>
                {b.high ? <div className="w-3/4 max-w-6 rounded-t-sm bg-[#c3cad1]" style={{ height: `calc(${share(b.high)} - ${b.low ? 2 : 0}px)` }} /> : null}
                {b.low ? <div className={`w-3/4 max-w-6 bg-teal ${b.high ? "" : "rounded-t-sm"}`} style={{ height: share(b.low) }} /> : null}
              </div>
            ))}
          </div>
          {tip && over !== null ? (
            <div
              className="pointer-events-none absolute z-10 flex flex-col gap-0.5 rounded-lg bg-ink px-2.5 py-1.5 text-xs whitespace-nowrap text-white shadow-card"
              style={{ bottom: `min(calc(${share(tip.low + (tip.high ?? 0))} + 8px), calc(100% - 40px))`, left: `${((over + 0.5) / bars.length) * 100}%`, transform: `translateX(-${over < bars.length / 3 ? 15 : over < (2 * bars.length) / 3 ? 50 : 85}%)` }}
            >
              <span className="font-semibold">{tip.title}</span>
              {tip.lines.map((line) => (
                <span key={line}>{line}</span>
              ))}
            </div>
          ) : null}
        </div>
        <div className="flex h-4 text-[11px] leading-4 text-muted tabular-nums">
          {bars.map((b, i) => (
            <span key={b.key} className={`flex min-w-0 flex-1 ${i === 0 ? "justify-start" : i === bars.length - 1 ? "justify-end" : "justify-center"}`}>
              <span className="whitespace-nowrap">{b.tick}</span>
            </span>
          ))}
        </div>
      </div>
    </div>
  );
}

/** The same numbers as text. */
export function Numbers({ label, head, rows }: { label: string; head: string[]; rows: ReactNode[][] }) {
  return (
    <details className="text-xs">
      <summary className="w-fit cursor-pointer rounded-sm font-semibold text-teal hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal">{label}</summary>
      <div className="mt-2 max-h-60 overflow-auto rounded-control border border-line">
        <table className="w-full text-left tabular-nums">
          <thead className="sticky top-0 bg-canvas text-muted">
            <tr>
              {head.map((h) => (
                <th key={h} scope="col" className="px-3 py-1.5 font-medium">
                  {h}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((cells, i) => (
              <tr key={i} className="border-t border-line">
                {cells.map((c, j) =>
                  j === 0 ? (
                    <th key={j} scope="row" className="px-3 py-1.5 font-normal whitespace-nowrap">
                      {c}
                    </th>
                  ) : (
                    <td key={j} className="px-3 py-1.5">
                      {c}
                    </td>
                  ),
                )}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </details>
  );
}

export function LegendKey({ className, label }: { className: string; label: string }) {
  return (
    <span className="inline-flex items-center gap-1.5 text-[11px] font-medium text-muted">
      <span className={`size-2.5 rounded-xs ${className}`} aria-hidden />
      {label}
    </span>
  );
}
