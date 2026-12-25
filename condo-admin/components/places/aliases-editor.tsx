"use client";

import { CheckCircle2, Plus, X } from "lucide-react";
import { useState, useTransition } from "react";

import { Card, cls } from "@/components/ui";
import { replaceAliasesAction } from "@/lib/actions/places";
import type { PlaceAlias } from "@/lib/api-types";
import { ALIAS_LANG_LABEL, t } from "@/lib/strings";

type Row = PlaceAlias & { key: string };
type Props =
  | { mode: "local"; value: PlaceAlias[]; onChange: (next: PlaceAlias[]) => void }
  | { mode: "remote"; placeId: string; aliases: PlaceAlias[] };

const LANGS = Object.keys(ALIAS_LANG_LABEL) as PlaceAlias["lang"][];
const toRows = (list: PlaceAlias[], prefix: string): Row[] => list.map((a, i) => ({ ...a, key: `${prefix}-${i}` }));
const signature = (list: PlaceAlias[]) => JSON.stringify(list.map((a) => [a.alias.trim(), a.lang]));

/** Row errors from the API (`aliases[i].alias`, or `[i].alias` on the PUT). */
function rowErrors(fieldErrors: Record<string, string> | undefined): Record<number, string> {
  const out: Record<number, string> = {};
  for (const [field, message] of Object.entries(fieldErrors ?? {})) {
    const m = field.match(/^(?:aliases)?\[(\d+)\]/);
    if (m) out[Number(m[1])] ??= message;
  }
  return out;
}

/**
 * A04a aliases (en, am, am-Latn). Search matches them as well as the names. In `remote` mode Save replaces the
 * whole set (PUT /admin/v1/places/{id}/aliases); in `local` mode (new place) they go with the create request.
 */
export function AliasesEditor(props: Props) {
  const a = t.places.aliases;
  const remoteBase = props.mode === "remote" ? props.aliases : null;
  const [rows, setRows] = useState<Row[]>(() => toRows(props.mode === "remote" ? props.aliases : props.value, "a"));
  const [base, setBase] = useState(() => (remoteBase ? signature(remoteBase) : ""));
  const [generation, setGeneration] = useState(0);
  const [errors, setErrors] = useState<{ rows: Record<number, string>; general?: string }>({ rows: {} });
  const [saved, setSaved] = useState(false);
  const [pending, start] = useTransition();

  // After a save the server sends the stored set; it becomes the new baseline.
  if (remoteBase && signature(remoteBase) !== base) {
    setBase(signature(remoteBase));
    setGeneration(generation + 1);
    setRows(toRows(remoteBase, `a${generation + 1}`));
  }

  const clean = rows.filter((r) => r.alias.trim()).map(({ alias, lang }) => ({ alias: alias.trim(), lang }));
  const dupes = new Set<number>();
  rows.forEach((r, i) => {
    if (r.alias.trim() && rows.findIndex((x) => x.alias.trim() === r.alias.trim()) !== i) dupes.add(i);
  });
  const dirty = props.mode === "remote" && signature(clean) !== base;

  function update(next: Row[]) {
    setRows(next);
    setErrors({ rows: {} });
    setSaved(false);
    if (props.mode === "local") props.onChange(next.map(({ alias, lang }) => ({ alias, lang })));
  }

  function save() {
    if (props.mode !== "remote" || dupes.size) return;
    // Empty rows are dropped, so map row errors back through the indexes that were sent.
    const sentIndex = rows.map((r, i) => (r.alias.trim() ? i : -1)).filter((i) => i >= 0);
    start(async () => {
      const res = await replaceAliasesAction(props.placeId, clean);
      if (res.ok) {
        setSaved(true);
        setErrors({ rows: {} });
        return;
      }
      const byRow: Record<number, string> = {};
      for (const [i, msg] of Object.entries(rowErrors(res.fieldErrors))) byRow[sentIndex[Number(i)] ?? Number(i)] = msg;
      setErrors({ rows: byRow, general: Object.keys(byRow).length ? undefined : (res.detail ?? res.message) });
    });
  }

  const body = (
    <div className="flex flex-col gap-2.5">
      <div className="flex items-baseline gap-2">
        <h3 className={props.mode === "remote" ? "flex-1 text-base font-bold" : `flex-1 ${cls.label}`}>{a.title}</h3>
        <span className="text-[11px] text-muted">{a.hint}</span>
      </div>
      {rows.length === 0 ? <p className="text-xs text-muted">{a.empty}</p> : null}
      <ul className="flex flex-col gap-2">
        {rows.map((r, i) => {
          const err = errors.rows[i] ?? (dupes.has(i) ? a.duplicate : undefined);
          return (
            <li key={r.key} className="flex flex-col gap-1">
              <div className="flex items-center gap-2">
                <label className="sr-only" htmlFor={`${r.key}-alias`}>
                  {a.alias} {i + 1}
                </label>
                <input
                  id={`${r.key}-alias`}
                  value={r.alias}
                  maxLength={120}
                  lang={r.lang === "am" ? "am" : undefined}
                  aria-invalid={!!err || undefined}
                  onChange={(e) => update(rows.map((x) => (x.key === r.key ? { ...x, alias: e.target.value } : x)))}
                  className={`${cls.input} min-w-0 flex-1`}
                />
                <label className="sr-only" htmlFor={`${r.key}-lang`}>
                  {a.lang} {i + 1}
                </label>
                <select
                  id={`${r.key}-lang`}
                  value={r.lang}
                  onChange={(e) => update(rows.map((x) => (x.key === r.key ? { ...x, lang: e.target.value as PlaceAlias["lang"] } : x)))}
                  className={`${cls.input} w-28 shrink-0 text-xs`}
                  title={ALIAS_LANG_LABEL[r.lang]}
                >
                  {LANGS.map((l) => (
                    <option key={l} value={l}>
                      {l} · {ALIAS_LANG_LABEL[l]}
                    </option>
                  ))}
                </select>
                <button type="button" onClick={() => update(rows.filter((x) => x.key !== r.key))} className={cls.iconBtn} aria-label={`${t.common.remove} ${r.alias || a.alias}`}>
                  <X size={16} aria-hidden />
                </button>
              </div>
              {err ? <p className="text-xs font-medium text-danger">{err}</p> : null}
            </li>
          );
        })}
      </ul>
      <button
        type="button"
        onClick={() => update([...rows, { alias: "", lang: "en", key: crypto.randomUUID() }])}
        className="inline-flex items-center gap-1.5 self-start text-[13px] font-semibold text-teal hover:text-teal-dark"
      >
        <Plus size={14} aria-hidden />
        {a.add}
      </button>
      {errors.general ? <p className="text-xs font-medium text-danger">{errors.general}</p> : null}
      {props.mode === "remote" ? (
        <>
          <div className="flex items-center gap-2">
            <button type="button" onClick={save} disabled={pending || !dirty || dupes.size > 0} className={`${cls.btnSecondary} h-10 flex-1 text-[13px]`}>
              {pending ? t.common.saving : a.save}
            </button>
            {saved && !dirty ? (
              <span role="status" className="inline-flex items-center gap-1 text-xs font-semibold text-success">
                <CheckCircle2 size={14} aria-hidden />
                {a.saved}
              </span>
            ) : null}
          </div>
          <p className="text-[11px] text-muted">{a.replaceNote}</p>
        </>
      ) : null}
    </div>
  );

  return props.mode === "remote" ? <Card className="p-5">{body}</Card> : body;
}
