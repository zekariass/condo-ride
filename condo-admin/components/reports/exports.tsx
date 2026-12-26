"use client";

import { Download, Loader2 } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";

import { cell, SectionTitle, Table, TwoLines } from "@/components/payments/parts";
import { fieldError } from "@/components/payments/use-submission";
import { NoticeBanner, type Notice } from "@/components/pricing/parts";
import { describedBy, Field } from "@/components/routes/field";
import { Card, cls, EmptyState, ErrorState } from "@/components/ui";
import { LoadMore, usePaged } from "@/components/verification/list-parts";
import { listExportsAction } from "@/lib/actions/reports";
import type { ActionError } from "@/lib/api";
import type { ExportEntry, ExportKind, ExportPage } from "@/lib/api-types-m7d";
import { formatAddisDateTime, formatDay } from "@/lib/format";
import { MOST_DAYS, rangeError } from "@/lib/reports";
import { t } from "@/lib/strings";

const e = t.reports.exports;

type Props = { kinds: ExportKind[]; today: string; files: ExportPage | null; error: string | null };

/** A13a · Files for the authorities, and which ones were made (Figma 109:426). */
export function Exports({ kinds, today, files, error }: Props) {
  return (
    <div className="grid grid-cols-1 items-start gap-4 xl:grid-cols-[2fr_3fr]">
      <NewFile kinds={kinds} today={today} />
      <FilesMade files={files} error={error} />
    </div>
  );
}

function NewFile({ kinds, today }: { kinds: ExportKind[]; today: string }) {
  const router = useRouter();
  const [form, setForm] = useState({ kind: kinds[0], from: `${today.slice(0, 7)}-01`, to: today, recipient: "", reason: "" });
  const [checked, setChecked] = useState(false);
  const [making, setMaking] = useState(false);
  const [refused, setRefused] = useState<ActionError | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);

  const range = rangeError(form.from, form.to, today, form.kind);
  const errors = {
    range: checked && range ? (range === "long" ? t.reports.range.long(MOST_DAYS[form.kind]) : t.reports.range[range]) : (fieldError(refused, "from") ?? fieldError(refused, "to")),
    recipient: checked && !form.recipient.trim() ? e.needed : fieldError(refused, "recipient"),
    reason: checked && !form.reason.trim() ? e.needed : fieldError(refused, "reason"),
  };

  function change(next: Partial<typeof form>) {
    setForm({ ...form, ...next });
    setRefused(null);
    setNotice(null);
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    setChecked(true);
    setNotice(null);
    if (range || !form.recipient.trim() || !form.reason.trim()) return;
    setMaking(true);
    setRefused(null);
    try {
      const res = await fetch("/reports/exports/file", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(form) });
      if (!res.ok) {
        const refusal = (await res.json().catch(() => null)) as ActionError | null;
        if (refusal?.code === "UNAUTHENTICATED") return router.push("/login?reason=expired");
        setRefused(refusal);
        setNotice({ tone: "danger", text: refusal?.message ?? t.dashboard.failed });
        return;
      }
      const name = /filename="([^"]+)"/.exec(res.headers.get("Content-Disposition") ?? "")?.[1] ?? "export.csv";
      save(await res.blob(), name);
      setNotice({ tone: "success", text: e.made(name) });
      setChecked(false);
      router.refresh();
    } catch {
      setNotice({ tone: "danger", text: t.dashboard.failed });
    } finally {
      setMaking(false);
    }
  }

  return (
    <Card className="p-4.5">
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <SectionTitle title={e.new} />
        <Field id="export-kind" label={e.what}>
          <select id="export-kind" value={form.kind} onChange={(x) => change({ kind: x.target.value as ExportKind })} className={cls.input}>
            {kinds.map((kind) => (
              <option key={kind} value={kind}>
                {e.kind[kind]}
              </option>
            ))}
          </select>
        </Field>
        <div className="flex flex-col gap-1.5">
          <div className="grid grid-cols-2 gap-3">
            {(["from", "to"] as const).map((end) => (
              <Field key={end} id={`export-${end}`} label={e[end]}>
                <input
                  id={`export-${end}`}
                  type="date"
                  max={today}
                  value={form[end]}
                  onChange={(x) => change({ [end]: x.target.value })}
                  aria-invalid={!!errors.range || undefined}
                  aria-describedby={errors.range ? "export-range-error" : undefined}
                  className={cls.input}
                />
              </Field>
            ))}
          </div>
          {errors.range ? (
            <p id="export-range-error" className="text-xs font-medium text-danger">
              {errors.range}
            </p>
          ) : null}
        </div>
        {(
          [
            ["recipient", e.recipient, e.recipientHint, 120],
            ["reason", e.reason, e.reasonHint, 300],
          ] as const
        ).map(([name, label, hint, max]) => (
          <Field key={name} id={`export-${name}`} label={label} hint={hint} error={errors[name]}>
            <input
              id={`export-${name}`}
              value={form[name]}
              maxLength={max}
              autoComplete="off"
              onChange={(x) => change({ [name]: x.target.value })}
              aria-invalid={!!errors[name] || undefined}
              aria-describedby={describedBy(`export-${name}`, errors[name], hint)}
              className={cls.input}
            />
          </Field>
        ))}
        <div className="flex flex-col gap-1 rounded-control bg-teal-bg px-3.5 py-3 text-xs" aria-live="polite">
          <span className="font-semibold text-teal-dark">{e.inIt}</span>
          <span>{e.contents[form.kind]}</span>
        </div>
        <NoticeBanner notice={notice} />
        <button type="submit" disabled={making} className={`${cls.btnPrimary} self-start`}>
          {making ? <Loader2 size={16} className="animate-spin" aria-hidden /> : <Download size={16} aria-hidden />}
          {making ? e.making : e.download}
        </button>
        <p className="text-xs text-muted">{e.kept}</p>
      </form>
    </Card>
  );
}

function save(file: Blob, name: string) {
  const url = URL.createObjectURL(file);
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  link.click();
  // The download has its own hold on the file once it has begun.
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

function FilesMade({ files, error }: Pick<Props, "files" | "error">) {
  const { items, hasMore, loadMore, loading, error: moreError } = usePaged<ExportEntry>(files, listExportsAction);
  return (
    <Card className="flex flex-col gap-3 p-4.5">
      <SectionTitle title={e.list} />
      {error ? (
        <ErrorState message={error} />
      ) : !items.length ? (
        <EmptyState message={e.empty} />
      ) : (
        <>
          <Table head={Object.values(e.col)}>
            {items.map((x) => (
              <tr key={x.id} className="border-t border-line align-top">
                <th scope="row" className={`${cell} font-normal`}>
                  <TwoLines top={e.kind[x.kind]} sub={`${x.from === x.to ? formatDay(x.from) : `${formatDay(x.from)} – ${formatDay(x.to)}`} · ${e.lines(x.lines)}`} />
                </th>
                <td className={cell}>
                  <TwoLines top={x.recipient} sub={x.reason} />
                </td>
                <td className={`${cell} whitespace-nowrap`}>
                  <TwoLines top={x.madeBy} sub={formatAddisDateTime(x.madeAt)} />
                </td>
              </tr>
            ))}
          </Table>
          <LoadMore shown={e.showing(items.length)} label={e.more} hasMore={hasMore} loading={loading} error={moreError} onMore={loadMore} />
        </>
      )}
    </Card>
  );
}
