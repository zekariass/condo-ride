"use client";

import { AlertCircle, CheckCircle2, Plus, X } from "lucide-react";
import { useState, useTransition } from "react";

import { Banner, cls } from "@/components/ui";
import { saveServiceWindowsAction, type ActionResult } from "@/lib/actions/routes";
import type { ServiceWindow } from "@/lib/api-types";
import { t, WEEKDAYS } from "@/lib/strings";

type Range = { key: string; start: string; end: string };
type Week = Record<number, Range[]>;

const h = t.routes.hours;

function toWeek(windows: ServiceWindow[]): Week {
  const week: Week = { 1: [], 2: [], 3: [], 4: [], 5: [], 6: [], 7: [] };
  windows
    .toSorted((a, b) => a.weekday - b.weekday || a.start.localeCompare(b.start))
    .forEach((w, i) => week[w.weekday]?.push({ key: `w${i}`, start: w.start, end: w.end }));
  return week;
}

const toWindows = (week: Week): ServiceWindow[] =>
  WEEKDAYS.flatMap(({ value }) => week[value].map(({ start, end }) => ({ weekday: value, start, end })));

/** Per weekday: end after start, and no overlaps. Keys are `${weekday}:${index}`. */
function validate(week: Week): Record<string, string> {
  const errors: Record<string, string> = {};
  for (const { value } of WEEKDAYS) {
    const ranges = week[value];
    ranges.forEach((r, i) => {
      if (!r.start || !r.end || r.start >= r.end) errors[`${value}:${i}`] = h.invalidRange;
    });
    const sorted = ranges.map((r, i) => ({ ...r, i })).toSorted((a, b) => a.start.localeCompare(b.start));
    for (let k = 1; k < sorted.length; k++) {
      if (sorted[k].start < sorted[k - 1].end) errors[`${value}:${sorted[k].i}`] ??= h.overlap;
    }
  }
  return errors;
}

/** Service-hours editor (A03 "Service & peak hours") → PUT /admin/v1/routes/{id}/service-windows. Addis Ababa local times. */
export function ServiceHoursEditor({ routeId, windows, readOnly }: { routeId: string; windows: ServiceWindow[]; readOnly: boolean }) {
  const [week, setWeek] = useState<Week>(() => toWeek(windows));
  const [result, setResult] = useState<ActionResult | null>(null);
  const [pending, start] = useTransition();
  const errors = validate(week);
  const norm = (ws: ServiceWindow[]) => JSON.stringify(ws.toSorted((a, b) => a.weekday - b.weekday || a.start.localeCompare(b.start)));
  const dirty = norm(toWindows(week)) !== norm(windows);

  function update(day: number, fn: (ranges: Range[]) => Range[]) {
    setWeek((w) => ({ ...w, [day]: fn(w[day]) }));
    setResult(null);
  }

  function addRange(day: number) {
    update(day, (ranges) => {
      const last = ranges.at(-1);
      const start = last && last.end < "21:00" ? last.end : "06:00";
      const [hh, mm] = start.split(":").map(Number);
      const end = `${String(Math.min(hh + 3, 23)).padStart(2, "0")}:${hh + 3 > 23 ? "59" : String(mm).padStart(2, "0")}`;
      return [...ranges, { key: crypto.randomUUID(), start, end }];
    });
  }

  function save() {
    start(async () => setResult(await saveServiceWindowsAction(routeId, toWindows(week))));
  }

  return (
    <div className="flex flex-col gap-3">
      <p className="text-xs text-muted">{h.help}</p>
      <ul className="flex flex-col divide-y divide-line rounded-control border border-line">
        {WEEKDAYS.map(({ value, short, long }) => (
          <li key={value} className="flex items-start gap-2 px-2.5 py-2">
            <span className="w-9 shrink-0 pt-1.5 text-xs font-semibold text-ink" title={long}>
              {short}
            </span>
            <div className="flex min-w-0 flex-1 flex-col gap-1.5">
              {week[value].length === 0 ? <span className="pt-1.5 text-xs text-muted">{h.closed}</span> : null}
              {week[value].map((r, i) => {
                const err = errors[`${value}:${i}`];
                return (
                  <div key={r.key} className="flex flex-col gap-1">
                    <div className="flex items-center gap-1.5">
                      <label className="sr-only" htmlFor={`${r.key}-start`}>{`${long} ${h.from}`}</label>
                      <input
                        id={`${r.key}-start`}
                        type="time"
                        step={300}
                        value={r.start}
                        disabled={readOnly}
                        aria-invalid={!!err || undefined}
                        onChange={(e) => update(value, (rs) => rs.map((x) => (x.key === r.key ? { ...x, start: e.target.value } : x)))}
                        className={`${cls.input} h-8 w-24 px-2 text-xs tabular-nums`}
                      />
                      <span className="text-xs text-muted" aria-hidden>
                        –
                      </span>
                      <label className="sr-only" htmlFor={`${r.key}-end`}>{`${long} ${h.to}`}</label>
                      <input
                        id={`${r.key}-end`}
                        type="time"
                        step={300}
                        value={r.end}
                        disabled={readOnly}
                        aria-invalid={!!err || undefined}
                        onChange={(e) => update(value, (rs) => rs.map((x) => (x.key === r.key ? { ...x, end: e.target.value } : x)))}
                        className={`${cls.input} h-8 w-24 px-2 text-xs tabular-nums`}
                      />
                      {!readOnly ? (
                        <button type="button" className={cls.iconBtn} onClick={() => update(value, (rs) => rs.filter((x) => x.key !== r.key))} aria-label={`${t.common.remove} ${long} ${r.start}–${r.end}`}>
                          <X size={14} aria-hidden />
                        </button>
                      ) : null}
                    </div>
                    {err ? <p className="text-[11px] font-medium text-danger">{err}</p> : null}
                  </div>
                );
              })}
            </div>
            {!readOnly ? (
              <button type="button" className={cls.iconBtn} onClick={() => addRange(value)} aria-label={`${h.addRange}: ${long}`} title={h.addRange}>
                <Plus size={14} aria-hidden />
              </button>
            ) : null}
          </li>
        ))}
      </ul>
      {!readOnly ? (
        <div className="flex flex-wrap items-center gap-2">
          <button type="button" className={cls.btnSecondary} disabled={pending || !dirty || Object.keys(errors).length > 0} onClick={save}>
            {pending ? t.common.saving : h.save}
          </button>
          <button
            type="button"
            className="text-xs font-semibold text-teal hover:text-teal-dark disabled:opacity-40"
            disabled={week[1].length === 0}
            onClick={() => {
              setWeek((w) => {
                const copy = (d: number) => w[1].map((r) => ({ ...r, key: `${d}-${crypto.randomUUID()}` }));
                return { ...w, 2: copy(2), 3: copy(3), 4: copy(4), 5: copy(5) };
              });
              setResult(null);
            }}
          >
            {h.copyWeekdays}
          </button>
        </div>
      ) : null}
      {result ? (
        result.ok ? (
          <Banner tone="success">
            <CheckCircle2 size={16} className="mt-px shrink-0" aria-hidden />
            <span>{h.saved}</span>
          </Banner>
        ) : (
          <Banner tone="danger">
            <AlertCircle size={16} className="mt-px shrink-0" aria-hidden />
            <span>{result.message}</span>
          </Banner>
        )
      ) : null}
    </div>
  );
}
