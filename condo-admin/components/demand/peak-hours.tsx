"use client";

import { Plus } from "lucide-react";
import { useState, useTransition } from "react";

import { Modal } from "@/components/modal";
import { cell, ErrorBanner, SectionTitle, Table, wideSecondary } from "@/components/payments/parts";
import { NoticeBanner, type Notice } from "@/components/pricing/parts";
import { Card, cls, EmptyState, StatusBadge } from "@/components/ui";
import { Pill } from "@/components/verification/badges";
import { savePeakHoursAction } from "@/lib/actions/demand";
import type { RoutePeakHours } from "@/lib/api-types-m5";
import { DAY_CHOICES, describeHours, rowErrors, toRows, toWindows, type DayChoice, type PeakRow } from "@/lib/peak-hours";
import { t } from "@/lib/strings";

import { RouteName } from "./parts";

const h = t.demand.hours;

/** A09b · When each route is busiest (Figma 94:869, dialog 94:1280). */
export function PeakHoursTable({ routes, manage }: { routes: RoutePeakHours[]; manage: boolean }) {
  const [editing, setEditing] = useState<RoutePeakHours | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const usual = routes.find((route) => !route.own);
  return (
    <>
      <NoticeBanner notice={notice} />
      <Card className="flex flex-col gap-3 p-4.5">
        <SectionTitle title={h.title} body={usual ? h.usual(describeHours(usual.windows) || h.none) : undefined} />
        {routes.length === 0 ? (
          <EmptyState message={h.empty} />
        ) : (
          <Table head={Object.values(h.col).slice(0, manage ? undefined : -1)} hiddenLast={manage}>
            {routes.map((route) => (
              <tr key={route.id} className="border-t border-line">
                <th scope="row" className={`${cell} font-normal`}>
                  <span className="flex flex-wrap items-center gap-2">
                    <RouteName route={route} />
                    {route.status === "ACTIVE" ? null : <StatusBadge status={route.status} />}
                  </span>
                </th>
                <td className={`${cell} tabular-nums`}>{describeHours(route.windows) || <span className="text-muted">{h.none}</span>}</td>
                <td className={cell}>
                  <Pill tone={route.own ? "info" : "muted"} dot={false}>
                    {route.own ? h.own : h.isUsual}
                  </Pill>
                </td>
                {manage ? (
                  <td className={`${cell} text-right`}>
                    <button
                      type="button"
                      className={cls.btnSecondary}
                      aria-label={`${h.change}: ${route.code}`}
                      onClick={() => {
                        setNotice(null);
                        setEditing(route);
                      }}
                    >
                      {h.change}
                    </button>
                  </td>
                ) : null}
              </tr>
            ))}
          </Table>
        )}
      </Card>
      {editing ? (
        <PeakHoursDialog
          route={editing}
          onClose={() => setEditing(null)}
          onSaved={() => {
            setEditing(null);
            setNotice({ tone: "success", text: h.saved(editing.code) });
          }}
        />
      ) : null}
    </>
  );
}

function PeakHoursDialog({ route, onClose, onSaved }: { route: RoutePeakHours; onClose: () => void; onSaved: () => void }) {
  const [rows, setRows] = useState<(PeakRow & { key: string })[]>(() => toRows(route.windows).map((row, i) => ({ ...row, key: `r${i}` })));
  const [error, setError] = useState<string | null>(null);
  const [pending, start] = useTransition();
  const wrong = rowErrors(rows);
  const change = (key: string, patch: Partial<PeakRow>) => setRows((all) => all.map((row) => (row.key === key ? { ...row, ...patch } : row)));
  const send = (usual: boolean) =>
    start(async () => {
      const result = await savePeakHoursAction(route.id, usual ? null : toWindows(rows));
      if (result.ok) onSaved();
      else setError(result.message);
    });
  return (
    <Modal open onClose={onClose} labelledBy="peak-title" className="w-[min(37.5rem,calc(100vw-2rem))] p-6">
      <div className="flex flex-col gap-4">
        <header className="flex flex-col gap-0.5">
          <h2 id="peak-title" className="text-lg font-bold">
            {h.dialogTitle(route.code)}
          </h2>
          <p className="text-[13px] text-muted">{h.dialogBody(route.nameEn)}</p>
        </header>
        {error ? <ErrorBanner>{error}</ErrorBanner> : null}
        {rows.length ? (
          <ul className="flex flex-col gap-3">
            {rows.map((row, i) => (
              <li key={row.key} className="flex flex-col gap-1">
                <div className="flex flex-wrap items-center gap-2.5">
                  <span className="w-44">
                    <select aria-label={h.days} value={row.days} onChange={(e) => change(row.key, { days: e.target.value as DayChoice })} className={cls.input}>
                      {DAY_CHOICES.map((days) => (
                        <option key={days} value={days}>
                          {h.choice[days]}
                        </option>
                      ))}
                    </select>
                  </span>
                  <span className="w-32">
                    <input type="time" step={300} aria-label={h.from} aria-invalid={!!wrong[i] || undefined} value={row.start} onChange={(e) => change(row.key, { start: e.target.value })} className={`${cls.input} tabular-nums`} />
                  </span>
                  <span className="text-[13px] text-muted">{h.to}</span>
                  <span className="w-32">
                    <input type="time" step={300} aria-label={h.until} aria-invalid={!!wrong[i] || undefined} value={row.end} onChange={(e) => change(row.key, { end: e.target.value })} className={`${cls.input} tabular-nums`} />
                  </span>
                  <button type="button" className="text-[13px] font-semibold text-danger hover:underline focus-visible:outline-2 focus-visible:outline-danger" aria-label={`${t.common.remove}: ${h.choice[row.days]} ${row.start}–${row.end}`} onClick={() => setRows((all) => all.filter((x) => x.key !== row.key))}>
                    {t.common.remove}
                  </button>
                </div>
                {wrong[i] ? <p className="text-xs font-medium text-danger">{h.wrong[wrong[i]]}</p> : null}
              </li>
            ))}
          </ul>
        ) : null}
        <button
          type="button"
          className="inline-flex items-center gap-1 self-start text-[13px] font-semibold text-teal hover:text-teal-dark focus-visible:outline-2 focus-visible:outline-teal"
          onClick={() => setRows((all) => [...all, { key: crypto.randomUUID(), days: "12345", start: "", end: "" }])}
        >
          <Plus size={14} aria-hidden />
          {h.add}
        </button>
        <p className="text-xs text-muted">{h.help}</p>
        <footer className="flex flex-wrap items-center justify-between gap-2.5">
          {route.own ? (
            <button type="button" className={wideSecondary} disabled={pending} onClick={() => send(true)}>
              {h.useUsual}
            </button>
          ) : (
            <span />
          )}
          <span className="flex gap-2.5">
            <button type="button" className={wideSecondary} disabled={pending} onClick={onClose}>
              {t.common.cancel}
            </button>
            <button type="button" className={cls.btnPrimary} disabled={pending || Object.keys(wrong).length > 0} onClick={() => send(false)}>
              {pending ? t.common.saving : t.common.save}
            </button>
          </span>
        </footer>
      </div>
    </Modal>
  );
}
