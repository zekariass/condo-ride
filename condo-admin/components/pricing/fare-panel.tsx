"use client";

import { AlertTriangle, Plus } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState, useTransition } from "react";

import { RoleNote } from "@/components/role-gate";
import { Banner, cls } from "@/components/ui";
import { ActionDialog, problemText } from "@/components/verification/action-dialog";
import { StatusTabs } from "@/components/verification/list-parts";
import { Pill } from "@/components/verification/badges";
import { saveFareTableAction, type SaveResult } from "@/lib/actions/pricing";
import { CATEGORY_CODES, type FarePreview, type FareSource, type FareTable } from "@/lib/api-types-m3a";
import { formatAddisDateTime } from "@/lib/format";
import { birr, formatBirr, inputMinor, parseHundredths } from "@/lib/money";
import {
  baselineOf,
  fareTableStamp,
  inEffectAt,
  isOpen,
  newestFirst,
  nextAfter,
  pairKey,
  percentChange,
  phaseOf,
  sectionsOf,
  type RouteStop,
} from "@/lib/pricing";
import type { PricingAccess } from "@/lib/roles";
import { categoryLabel, t } from "@/lib/strings";

import { Decision } from "./decision";
import { FareMatrix, matrixPositions, type Cell } from "./fare-matrix";
import { AmountField, Difference, NoteField, NoticeBanner, PhaseBadge, startFrom, StartField, startIso, TitledBanner, UnsavedGuard, type Notice } from "./parts";
import { amountError, stepError, whenText } from "./text";

const p = t.pricing;
const f = p.fares;

/** One section's price under a set of rules; `fare` is null when the amount is not known yet. */
type PriceAt = { fare: number | null; source: FareSource };
type Prices = Map<string, PriceAt>;

export type FarePanelProps = {
  route: { id: string; code: string; nameEn: string; stops: RouteStop[] };
  category: string;
  /** Every version for this route and category. */
  tables: FareTable[];
  selectedId: string | null;
  /** Server time of the render, so the server and the browser agree on what is live. */
  now: number;
  access: PricingAccess;
  /** Prices charged now; prices when the selected change would start; prices with the selected version. */
  previews: { now: FarePreview | null; base: FarePreview | null; selected: FarePreview | null };
  /** Why previews are missing, unless it is simply that no price rule is live yet. */
  previewError: string | null;
};

function pricesFrom(preview: FarePreview | null, table: FareTable | undefined): Prices {
  const out: Prices = new Map();
  for (const e of table?.entries ?? [])
    out.set(pairKey(e.fromPlaceId, e.toPlaceId), { fare: e.farePerSeat.amountMinor, source: "FARE_TABLE" });
  for (const s of preview?.sections ?? []) out.set(pairKey(s.fromPlaceId, s.toPlaceId), { fare: s.price.farePerSeat.amountMinor, source: s.source });
  return out;
}

const priceOf = (prices: Prices, key: string): PriceAt => prices.get(key) ?? { fare: null, source: "DISTANCE_RULE" };
const differs = (a: PriceAt, b: PriceAt) => a.source !== b.source || (a.fare !== null && b.fare !== null && a.fare !== b.fare);

const nowText = (x: PriceAt) => (x.source === "DISTANCE_RULE" ? f.liveDistance(x.fare === null ? null : formatBirr(x.fare)) : f.live(x.fare === null ? "" : formatBirr(x.fare)));

export const fareHref = (routeId: string, category: string, version?: string) =>
  `/routes/${encodeURIComponent(routeId)}/pricing?category=${encodeURIComponent(category)}${version ? `&version=${encodeURIComponent(version)}` : ""}`;

/** A03b/A03c: fixed fares of one route and vehicle category, their versions, and the draft → approval flow. */
export function FarePanel(props: FarePanelProps) {
  const { route, category, tables, now, access, previews } = props;
  const router = useRouter();
  const [notice, setNotice] = useState<Notice | null>(null);
  const [creating, setCreating] = useState(false);

  const live = inEffectAt(tables, now);
  const selected = tables.find((x) => x.id === props.selectedId);
  const open = newestFirst(tables).find(isOpen);
  const change = selected && isOpen(selected) ? selected : undefined;
  const baseline = change ? baselineOf(change, tables, now) : live;
  const base = pricesFrom(previews.base, baseline);
  const editing = access.edit && (creating || selected?.status === "DRAFT");

  function saved(res: Extract<SaveResult, { ok: true }>, submitted: boolean) {
    setCreating(false);
    setNotice(
      res.submitError
        ? { tone: "danger", text: p.form.savedNotSubmitted(problemText(res.submitError)) }
        : { tone: "success", text: submitted ? p.form.submitted : p.form.saved },
    );
    router.replace(fareHref(route.id, category, res.id), { scroll: false });
  }

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <StatusTabs label={f.category} tabs={CATEGORY_CODES.map((c) => ({ value: c, label: categoryLabel(c) }))} current={category} href={(c) => fareHref(route.id, c)} />
        {access.edit && !open && !creating && selected ? (
          <button type="button" className={cls.btnPrimary} onClick={() => (setNotice(null), setCreating(true))}>
            <Plus size={16} aria-hidden />
            {p.form.newDraft}
          </button>
        ) : null}
      </div>

      {tables.length > 1 && !creating ? (
        <StatusTabs
          label={f.versions}
          tabs={newestFirst(tables).map((x) => ({ value: x.id, label: `${p.version(x.version)} · ${x.status === "DRAFT" && x.returnReason ? p.returned : p.phase[phaseOf(x, now)]}` }))}
          current={selected?.id ?? ""}
          href={(id) => fareHref(route.id, category, id)}
        />
      ) : null}

      <Facts live={live} selected={creating ? undefined : selected} now={now} previews={previews} />
      {props.previewError ? <NoticeBanner notice={{ tone: "danger", text: `${f.previewFailed} ${props.previewError}` }} /> : null}
      <NoticeBanner notice={notice} />
      {!access.edit && !access.approve ? <RoleNote title={p.readOnlyTitle} body={p.readOnlyBody(access.myRoles)} /> : null}

      {change?.status === "DRAFT" && change.returnReason ? (
        <TitledBanner tone="danger" title={p.review.returnedTitle(change.returnReason)}>
          {p.review.returnedBody}
        </TitledBanner>
      ) : null}

      {editing ? (
        <FareEditor
          key={creating ? "new" : selected!.id}
          route={route}
          category={category}
          table={creating ? undefined : selected}
          copyOf={creating ? (live ?? selected) : undefined}
          base={base}
          distance={distancePrices(previews)}
          now={now}
          onSaved={saved}
          onCancel={creating ? () => setCreating(false) : undefined}
        />
      ) : (
        <>
          {change ? (
            <Review
              route={route}
              table={change}
              baseline={baseline}
              tables={tables}
              base={base}
              next={pricesFrom(previews.selected, change)}
              now={now}
              access={access}
              onDone={setNotice}
            />
          ) : null}
          {!selected ? (
            <TitledBanner tone="info" title={f.emptyTitle}>
              {f.emptyBody}
            </TitledBanner>
          ) : null}
          {!selected && access.edit ? (
            <div>
              <button type="button" className={cls.btnPrimary} onClick={() => (setNotice(null), setCreating(true))}>
                <Plus size={16} aria-hidden />
                {f.add}
              </button>
            </div>
          ) : null}
          <ReadMatrix route={route} table={selected} isLive={!selected || selected === live} base={base} next={pricesFrom(previews.selected ?? (selected && selected !== live ? null : previews.now), selected)} />
        </>
      )}
    </div>
  );
}

/** Distance-rule amounts known from the previews, for sections without a fixed fare. */
function distancePrices(previews: FarePanelProps["previews"]): Map<string, number> {
  const out = new Map<string, number>();
  for (const preview of [previews.now, previews.base, previews.selected])
    for (const s of preview?.sections ?? []) if (s.source === "DISTANCE_RULE") out.set(pairKey(s.fromPlaceId, s.toPlaceId), s.price.farePerSeat.amountMinor);
  return out;
}

/** What is charged now, what the selected version would charge, and the split between driver and platform. */
function Facts({ live, selected, now, previews }: { live: FareTable | undefined; selected: FareTable | undefined; now: number; previews: FarePanelProps["previews"] }) {
  const other = selected && selected !== live ? selected : undefined;
  const full = (preview: FarePreview | null) => (preview ? ` · ${f.fullRoute(formatBirr(preview.fullRoute.farePerSeat.amountMinor))}` : "");
  const split = other ? previews.selected : previews.now;
  const box = "flex min-w-0 flex-col items-start gap-1.5 rounded-control border border-line px-3.5 py-3";
  return (
    <div className="grid gap-3 md:grid-cols-[repeat(auto-fit,minmax(14rem,1fr))]">
      <div className={box} data-fact="live">
        <Pill tone="success">{p.phase.LIVE}</Pill>
        <span className="text-sm font-semibold">{(live ? p.version(live.version) : f.liveNone) + full(previews.now)}</span>
        <span className="text-xs text-muted">{live ? f.charged(whenText(live, now)) : f.liveNoneBody}</span>
      </div>
      {other ? (
        <div className={box} data-fact="selected">
          <PhaseBadge rule={other} now={now} />
          <span className="text-sm font-semibold">{p.version(other.version) + full(previews.selected)}</span>
          <span className="text-xs text-muted">{phaseOf(other, now) === "ENDED" ? whenText(other, now) : f.notCharged(whenText(other, now))}</span>
        </div>
      ) : null}
      {split ? (
        <div className={box} data-fact="split">
          <Pill tone="info" dot={false}>
            {f.split(other ? p.version(other.version).toLowerCase() : p.phase.LIVE.toLowerCase())}
          </Pill>
          <span className="text-sm font-semibold">{f.driverKeeps(formatBirr(split.fullRoute.driverNet.amountMinor))}</span>
          <span className="text-xs text-muted">{f.commission(formatBirr(split.fullRoute.commission.amountMinor), formatBirr(split.fullRoute.farePerSeat.amountMinor))}</span>
        </div>
      ) : !other || isOpen(other) ? (
        <div className={box}>
          <Pill tone="warning" dot={false}>
            {f.noPreview}
          </Pill>
          <span className="text-xs text-muted">{f.noPreviewBody}</span>
        </div>
      ) : null}
    </div>
  );
}

function staleSections(table: FareTable | undefined, stops: RouteStop[]): string[] {
  const allowed = new Set(sectionsOf(stops).map((s) => s.key));
  return (table?.entries ?? []).filter((e) => !allowed.has(pairKey(e.fromPlaceId, e.toPlaceId))).map((e) => `${e.fromNameEn} → ${e.toNameEn}`);
}

function StaleBanner({ text }: { text: string }) {
  return (
    <Banner tone="warning">
      <AlertTriangle size={18} className="mt-px shrink-0" aria-hidden />
      <span>{text}</span>
    </Banner>
  );
}

function MatrixTitle({ title, hint }: { title: string; hint: string }) {
  return (
    <div className="flex flex-col gap-0.5">
      <h3 className={cls.sectionTitle}>{title}</h3>
      <p className="text-xs text-muted">{hint}</p>
    </div>
  );
}

// ---------- Reading ----------

function ReadMatrix({ route, table, isLive, base, next }: { route: FarePanelProps["route"]; table: FareTable | undefined; isLive: boolean; base: Prices; next: Prices }) {
  const open = table !== undefined && isOpen(table);
  const stale = staleSections(table, route.stops);
  const cell = (key: string): Cell => {
    const x = priceOf(next, key);
    const before = priceOf(base, key);
    const changed = !isLive && differs(before, x);
    return {
      changed,
      content: (
        <div className="flex flex-col gap-0.5">
          <span className={`text-sm font-semibold tabular-nums ${x.source === "DISTANCE_RULE" ? "text-muted" : "text-ink"}`}>{x.fare === null ? "—" : formatBirr(x.fare)}</span>
          <span className="text-[11px] text-muted">{x.source === "DISTANCE_RULE" ? f.distance : f.fixed}</span>
          {changed ? <span className="text-[11px] font-medium text-teal-dark">{nowText(before)}</span> : null}
        </div>
      ),
    };
  };
  return (
    <section className="flex flex-col gap-2.5">
      <MatrixTitle title={open ? f.allTitle(table.version) : f.title} hint={open ? f.allHint : f.viewHint} />
      {stale.length ? <StaleBanner text={f.staleRead(stale.join(", "))} /> : null}
      <FareMatrix label={f.matrixLabel(route.nameEn)} stops={route.stops} cell={cell} />
    </section>
  );
}

function Review({
  route,
  table,
  baseline,
  tables,
  base,
  next,
  now,
  access,
  onDone,
}: {
  route: FarePanelProps["route"];
  table: FareTable;
  baseline: FareTable | undefined;
  tables: FareTable[];
  base: Prices;
  next: Prices;
  now: number;
  access: PricingAccess;
  onDone: (n: Notice) => void;
}) {
  const r = p.review;
  const following = nextAfter(table, tables, now);
  const sections = sectionsOf(route.stops);
  const rows = sections.map((s) => ({ ...s, before: priceOf(base, s.key), after: priceOf(next, s.key) })).filter((x) => differs(x.before, x.after));
  const who = table.submittedByName ? r.submittedBy(table.submittedByName) : table.createdByName ? r.createdBy(table.createdByName) : null;
  const money = (x: PriceAt) => (
    <>
      {x.fare === null ? "—" : formatBirr(x.fare)}
      {x.source === "DISTANCE_RULE" ? <span className="block text-[11px] text-muted">{f.distance}</span> : null}
    </>
  );
  return (
    <section className="flex flex-col gap-3" aria-labelledby="fare-review">
      <div className="flex flex-col gap-0.5">
        <h3 id="fare-review" className={cls.sectionTitle}>
          {baseline ? r.title(`${p.version(baseline.version).toLowerCase()} (${p.phase[phaseOf(baseline, now)].toLowerCase()})`) : r.titleFirst}
        </h3>
        <p className="text-xs text-muted">{[who, table.changeNote ? `“${table.changeNote}”` : null, whenText(table, now)].filter(Boolean).join(" · ")}</p>
      </div>
      {rows.length ? (
        <div className="overflow-x-auto rounded-control border border-line">
          <table className="w-full text-left text-[13px]" data-testid="fare-diff">
            <thead className="bg-canvas text-xs text-muted">
              <tr>
                {[r.section, r.live, r.next, r.difference].map((h) => (
                  <th key={h} scope="col" className="px-3.5 py-2.5 font-medium">
                    {h}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {rows.map(({ key, from, to, before, after }) => (
                <tr key={key} className="border-t border-line align-top">
                  <th scope="row" className="px-3.5 py-2.5 font-semibold">
                    {from.nameEn} → {to.nameEn}
                  </th>
                  <td className="px-3.5 py-2.5 tabular-nums">{money(before)}</td>
                  <td className="px-3.5 py-2.5 tabular-nums">{money(after)}</td>
                  <td className="px-3.5 py-2.5">
                    {before.fare !== null && after.fare !== null ? <Difference from={before.fare} to={after.fare} percent={percentChange(before.fare, after.fare)} /> : null}
                    {before.source !== after.source ? <span className="block text-[11px] text-muted">{after.source === "FARE_TABLE" ? r.added : r.removed}</span> : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p className="text-[13px]">{r.noChange}</p>
      )}
      <p className="text-xs text-muted">
        {[
          rows.length ? r.same(sections.length - rows.length) : null,
          baseline && baseline.roundingStepMinor !== table.roundingStepMinor ? r.stepChanged(formatBirr(baseline.roundingStepMinor), formatBirr(table.roundingStepMinor)) : null,
          following ? r.runsUntil(following.version, formatAddisDateTime(following.effectiveFrom)) : null,
          r.booked,
        ]
          .filter(Boolean)
          .join(" ")}
      </p>
      <Decision kind="fare-tables" rule={table} replaces={baseline} next={following} seen={fareTableStamp(table, tables, now)} now={now} access={access} onDone={onDone} />
    </section>
  );
}

// ---------- Editing ----------

/** "45.5" and "45.50" are the same amount. */
const sameAmount = (a: string, b: string) => a.trim() === b.trim() || (parseHundredths(a) !== null && parseHundredths(a) === parseHundredths(b));

type EditorErrors = { cells: Record<string, string>; step?: string; start?: string; general?: string };

function FareEditor({
  route,
  category,
  table,
  copyOf,
  base,
  distance,
  now,
  onSaved,
  onCancel,
}: {
  route: FarePanelProps["route"];
  category: string;
  /** The draft being changed; absent for a new one. */
  table: FareTable | undefined;
  copyOf: FareTable | undefined;
  base: Prices;
  distance: Map<string, number>;
  now: number;
  onSaved: (res: Extract<SaveResult, { ok: true }>, submitted: boolean) => void;
  onCancel?: () => void;
}) {
  const source = table ?? copyOf;
  const sections = sectionsOf(route.stops);
  const positions = matrixPositions(route.stops);
  const initial = {
    values: Object.fromEntries(
      sections.map(({ key }) => {
        const e = source?.entries.find((x) => pairKey(x.fromPlaceId, x.toPlaceId) === key);
        return [key, e ? inputMinor(e.farePerSeat.amountMinor) : ""];
      }),
    ) as Record<string, string>,
    step: inputMinor(source?.roundingStepMinor ?? 100),
    start: startFrom(table, now),
    note: table?.changeNote ?? "",
  };
  const [values, setValues] = useState(initial.values);
  const [step, setStep] = useState(initial.step);
  const [start, setStart] = useState(initial.start);
  const [note, setNote] = useState(initial.note);
  const [server, setServer] = useState<EditorErrors>({ cells: {} });
  const [confirming, setConfirming] = useState(false);
  const [saving, startSave] = useTransition();

  const text = (key: string) => (values[key] ?? "").trim();
  const stepMinor = parseHundredths(step);
  const stepBad = stepError(stepMinor);
  const cellError = (key: string): string | undefined => {
    if (!text(key)) return undefined;
    const minor = parseHundredths(text(key));
    return amountError(minor, { fare: true, step: stepBad ? null : stepMinor }) ?? server.cells[key];
  };
  /** What the section would be charged with the typed amount. */
  const typed = (key: string): PriceAt => {
    const minor = parseHundredths(text(key));
    if (!text(key)) return { fare: distance.get(key) ?? null, source: "DISTANCE_RULE" };
    return { fare: minor, source: "FARE_TABLE" };
  };

  const invalid = sections.filter((s) => cellError(s.key) && !server.cells[s.key]).length;
  const changes = sections.filter((s) => differs(priceOf(base, s.key), typed(s.key))).length;
  const empty = sections.filter((s) => !text(s.key)).length;
  const dirty =
    sections.some((s) => !sameAmount(text(s.key), initial.values[s.key] ?? "")) ||
    !sameAmount(step, initial.step) ||
    note.trim() !== initial.note ||
    start.onDate !== initial.start.onDate ||
    (start.onDate && start.local !== initial.start.local);
  const stale = staleSections(source, route.stops);

  function edited(apply: () => void) {
    apply();
    setServer({ cells: {} });
  }

  /** Client checks; focuses the first amount to correct. */
  function ready(): boolean {
    const errors: EditorErrors = { cells: {} };
    if (stepBad) errors.step = stepBad;
    if (startIso(start) === null) errors.start = p.errors.futureStart;
    const firstBad = sections.find((s) => cellError(s.key));
    if (invalid) errors.general = p.errors.fix;
    else if (empty === sections.length && !copyOf && ![...base.values()].some((x) => x.source === "FARE_TABLE")) errors.general = f.needOne;
    const ok = !errors.step && !errors.start && !errors.general;
    if (!ok) {
      setServer(errors);
      if (invalid && firstBad) document.getElementById(`fare-${firstBad.key}`)?.focus();
    }
    return ok;
  }

  async function send(submit: boolean): Promise<SaveResult> {
    const filled = sections.filter((s) => text(s.key));
    const res = await saveFareTableAction(
      table?.id ?? null,
      {
        routeId: route.id,
        categoryCode: category,
        effectiveFrom: startIso(start) ?? undefined,
        roundingStepMinor: stepMinor ?? undefined,
        changeNote: note,
        entries: filled.map((s) => ({ fromPlaceId: s.from.placeId, toPlaceId: s.to.placeId, farePerSeat: birr(parseHundredths(text(s.key))!) })),
      },
      submit,
    );
    if (res.ok) onSaved(res, submit);
    else {
      const errors: EditorErrors = { cells: {}, general: problemText(res) };
      for (const [field, message] of Object.entries(res.fieldErrors ?? {})) {
        const at = /^entries(?:\[(\d+)\]|\.(\d+))/.exec(field);
        const section = at ? filled[Number(at[1] ?? at[2])] : undefined;
        if (section) errors.cells[section.key] ??= message;
        else if (field === "roundingStepMinor") errors.step = message;
        else if (field === "effectiveFrom") errors.start = message;
        else errors.general = message;
      }
      setServer(errors);
    }
    return res;
  }

  const cell = (key: string, from: RouteStop, to: RouteStop): Cell => {
    const id = `fare-${key}`;
    const error = cellError(key);
    const before = priceOf(base, key);
    const after = typed(key);
    const changed = !error && differs(before, after);
    const fallback = distance.get(key);
    return {
      changed,
      content: (
        <div className="flex flex-col gap-1">
          <input
            id={id}
            data-fare={positions.get(key)}
            inputMode="decimal"
            autoComplete="off"
            value={values[key] ?? ""}
            placeholder={fallback === undefined ? "" : inputMinor(fallback)}
            onFocus={(e) => e.target.select()}
            onChange={(e) => edited(() => setValues((v) => ({ ...v, [key]: e.target.value })))}
            aria-label={f.cellLabel(from.nameEn, to.nameEn)}
            aria-invalid={!!error || undefined}
            aria-describedby={`${id}-hint`}
            className={`${cls.input} h-8.5 px-2.5 font-semibold tabular-nums ${changed ? "border-teal" : ""}`}
          />
          <span id={`${id}-hint`} className="flex flex-col text-[11px] leading-snug">
            {error ? (
              <span className="font-medium text-danger">{error}</span>
            ) : (
              <>
                {!text(key) ? <span className="text-muted">{fallback === undefined ? f.distanceUnknown : f.distance}</span> : null}
                {changed ? <span className="font-medium text-teal-dark">{nowText(before)}</span> : text(key) ? <span className="text-muted">{f.same}</span> : null}
              </>
            )}
          </span>
        </div>
      ),
    };
  };

  const name = table ? p.version(table.version).toLowerCase() : p.form.newDraft.toLowerCase();
  return (
    <section className="flex flex-col gap-3.5">
      <UnsavedGuard dirty={dirty} />
      <div className="flex flex-wrap items-start justify-between gap-2">
        <MatrixTitle title={table ? f.title : `${f.newTitle} · ${f.title.toLowerCase()}`} hint={f.editHint} />
        {dirty ? <Pill tone="warning">{p.form.unsaved}</Pill> : null}
      </div>
      <p className="text-xs text-muted">{[copyOf ? p.form.copyOf(copyOf.version) : null, p.form.notCharged].filter(Boolean).join(" ")}</p>
      {stale.length ? <StaleBanner text={f.stale(stale.join(", "))} /> : null}
      <FareMatrix label={f.matrixLabel(route.nameEn)} stops={route.stops} cell={cell} />
      <p className="text-xs font-medium text-teal-dark" aria-live="polite">
        {[f.changed(changes), empty ? f.onDistance(empty) : null].filter(Boolean).join(" · ")}
        {invalid ? <span className="text-danger">{` · ${f.invalid(invalid)}`}</span> : null}
      </p>
      <div className="grid items-start gap-3 md:grid-cols-3">
        <StartField id="fare-start" value={start} onChange={(s) => edited(() => setStart(s))} error={server.start} />
        <AmountField id="fare-step" label={p.form.step} value={step} onChange={(v) => edited(() => setStep(v))} hint={p.form.stepHint} error={stepBad ?? server.step} />
        <NoteField id="fare-note" value={note} onChange={(v) => edited(() => setNote(v))} />
      </div>
      {server.general ? <NoticeBanner notice={{ tone: "danger", text: server.general }} /> : null}
      <div className="flex flex-wrap gap-2">
        <button type="button" className={cls.btnPrimary} disabled={saving} onClick={() => ready() && setConfirming(true)}>
          {p.form.submit}
        </button>
        <button
          type="button"
          className={`${cls.btnSecondary} h-10 text-[13px]`}
          disabled={saving || (!!table && !dirty)}
          onClick={() => {
            if (ready()) startSave(async () => void (await send(false)));
          }}
        >
          {saving ? t.common.saving : p.form.save}
        </button>
        {dirty || onCancel ? (
          <button
            type="button"
            className={`${cls.btnSecondary} h-10 text-[13px]`}
            disabled={saving}
            onClick={() => {
              if (onCancel) return onCancel();
              edited(() => {
                setValues(initial.values);
                setStep(initial.step);
                setStart(initial.start);
                setNote(initial.note);
              });
            }}
          >
            {onCancel && !dirty ? t.common.cancel : p.form.discard}
          </button>
        ) : null}
      </div>
      <ActionDialog
        open={confirming}
        onClose={() => setConfirming(false)}
        id="submit-fares"
        title={p.form.confirmTitle(name)}
        body={`${f.changed(changes)}. ${p.form.confirmBody}`}
        confirmLabel={p.form.submit}
        onConfirm={() => send(true)}
      />
    </section>
  );
}
