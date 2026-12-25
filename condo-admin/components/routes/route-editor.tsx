"use client";

import {
  closestCenter,
  DndContext,
  KeyboardSensor,
  PointerSensor,
  useSensor,
  useSensors,
  type DragEndEvent,
} from "@dnd-kit/core";
import { arrayMove, SortableContext, sortableKeyboardCoordinates, useSortable, verticalListSortingStrategy } from "@dnd-kit/sortable";
import { CSS } from "@dnd-kit/utilities";
import { AlertCircle, AlertTriangle, CheckCircle2, GripVertical, Loader2, X } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState, useTransition } from "react";

import { Banner, cls, EmptyState } from "@/components/ui";
import { previewRouteAction, saveRouteVersionAction } from "@/lib/actions/routes";
import type { LatLng, Place, PlaceType, RouteDetail, RouteLocationInput, RoutePreview } from "@/lib/api-types";
import { formatAddisDateTime, formatDuration, formatKm, formatOffset } from "@/lib/format";
import { PICKUP_RADIUS_M } from "@/lib/geo";
import { t } from "@/lib/strings";

import { PlaceSearch } from "./place-search";
import { RouteMap, type MapStop } from "./route-map";

type Stop = {
  key: string;
  placeId: string;
  nameEn: string;
  nameAm: string;
  type: PlaceType;
  location: LatLng;
  pickupAllowed: boolean;
  dropoffAllowed: boolean;
};

type Errors = { general: string[]; rows: Record<number, string> };

const NO_ERRORS: Errors = { general: [], rows: {} };
const s = t.routes.stops;

const ordered = (route: RouteDetail) => route.locations.toSorted((a, b) => a.seq - b.seq);

function fromRoute(route: RouteDetail): Stop[] {
  return ordered(route).map((l, i) => ({
      key: `${route.currentVersion?.id ?? "draft"}-${i}`,
      placeId: l.placeId,
      nameEn: l.place.nameEn,
      nameAm: l.place.nameAm,
      type: l.place.type,
      location: l.place.location,
      pickupAllowed: l.pickupAllowed,
      dropoffAllowed: l.dropoffAllowed,
    }));
}

const toInputs = (stops: Stop[]): RouteLocationInput[] =>
  stops.map(({ placeId, pickupAllowed, dropoffAllowed }) => ({ placeId, pickupAllowed, dropoffAllowed }));

const signature = (inputs: RouteLocationInput[]) => JSON.stringify(inputs);

/** Same checks the backend makes, so most mistakes show before saving. */
function validate(stops: Stop[]): Errors {
  const errors: Errors = { general: [], rows: {} };
  if (stops.length < 2) errors.general.push(s.minStops);
  stops.forEach((st, i) => {
    if (!st.pickupAllowed && !st.dropoffAllowed) errors.rows[i] = s.bothOff;
  });
  if (stops.length >= 2) {
    if (!stops[0].pickupAllowed) errors.rows[0] ??= s.firstPickup;
    if (!stops[stops.length - 1].dropoffAllowed) errors.rows[stops.length - 1] ??= s.lastDropoff;
  }
  return errors;
}

/** `locations[2].placeId` / `locations.2.placeId` → row 2; anything else is a general error. */
function mapServerErrors(fieldErrors: Record<string, string> | undefined, fallback: string): Errors {
  if (!fieldErrors) return { general: [fallback], rows: {} };
  const errors: Errors = { general: [], rows: {} };
  for (const [field, message] of Object.entries(fieldErrors)) {
    const m = field.match(/^locations(?:\[(\d+)\]|\.(\d+))/);
    const row = m ? Number(m[1] ?? m[2]) : NaN;
    if (Number.isInteger(row)) errors.rows[row] ??= message;
    else errors.general.push(message);
  }
  if (!errors.general.length && !Object.keys(errors.rows).length) errors.general.push(fallback);
  return errors;
}

type PreviewState = { sig: string; data: RoutePreview | null; error: string | null };

/**
 * Centre column of A03: map, totals and the ordered stop table. Saving creates a new immutable route version
 * (POST /admin/v1/routes/{id}/versions); while editing, POST /admin/v1/routes/preview draws the new line.
 */
export function RouteEditor({ route, canManage }: { route: RouteDetail; canManage: boolean }) {
  const dndId = useId();
  const savedSig = useMemo(() => signature(toInputs(fromRoute(route))), [route]);
  const [stops, setStops] = useState<Stop[]>(() => fromRoute(route));
  const [baseVersion, setBaseVersion] = useState(route.currentVersion?.id ?? null);
  const [serverErrors, setServerErrors] = useState<Errors>(NO_ERRORS);
  const [savedMsg, setSavedMsg] = useState<string | null>(null);
  const [preview, setPreview] = useState<PreviewState | null>(null);
  const [saving, startSave] = useTransition();
  const previewSeq = useRef(0);
  const readOnly = route.status === "RETIRED" || !canManage;

  // A new saved version arrived (after our save, or someone else's): start again from it.
  if ((route.currentVersion?.id ?? null) !== baseVersion) {
    setBaseVersion(route.currentVersion?.id ?? null);
    setStops(fromRoute(route));
    setServerErrors(NO_ERRORS);
  }

  const inputs = useMemo(() => toInputs(stops), [stops]);
  const sig = signature(inputs);
  const dirty = sig !== savedSig;
  const clientErrors = validate(stops);
  const errors: Errors = {
    general: [...new Set([...serverErrors.general, ...(dirty ? clientErrors.general : [])])],
    rows: { ...(dirty ? clientErrors.rows : {}), ...serverErrors.rows },
  };
  const canSave = dirty && !readOnly && clientErrors.general.length === 0 && Object.keys(clientErrors.rows).length === 0;

  const clientValid = clientErrors.general.length === 0 && Object.keys(clientErrors.rows).length === 0;

  useEffect(() => {
    // The backend would reject an invalid list anyway; keep the last line until the list is valid again.
    if (!dirty || !clientValid) return;
    const n = ++previewSeq.current;
    const timer = setTimeout(async () => {
      const res = await previewRouteAction(inputs);
      if (n !== previewSeq.current) return;
      setPreview({ sig, data: res.ok ? res.data : null, error: res.ok ? null : res.message });
    }, 400);
    return () => clearTimeout(timer);
  }, [dirty, clientValid, inputs, sig]);

  const livePreview = dirty && preview?.sig === sig ? preview : null;
  const previewPending = dirty && clientValid && preview?.sig !== sig;

  const totals = dirty
    ? livePreview?.data
      ? { distanceM: livePreview.data.distanceM, durationS: livePreview.data.typicalDurationS, source: livePreview.data.routingSource }
      : null
    : route.currentVersion
      ? { distanceM: route.currentVersion.distanceM, durationS: route.currentVersion.typicalDurationS, source: route.currentVersion.routingSource }
      : null;

  const offsets: (number | null)[] = stops.map((_, i) =>
    dirty ? (livePreview?.data?.locations[i]?.typicalOffsetS ?? null) : (ordered(route)[i]?.typicalOffsetS ?? null),
  );

  const mapStops: MapStop[] = useMemo(
    () => stops.map((st, i) => ({ key: st.key, seq: i + 1, name: st.nameEn, location: st.location, pickup: st.pickupAllowed })),
    [stops],
  );
  const line = dirty ? (livePreview?.data?.geometry ?? null) : (route.geometry ?? null);
  const straight = (dirty ? livePreview?.data?.routingSource : route.currentVersion?.routingSource) === "STRAIGHT_LINE";

  function edit(next: (prev: Stop[]) => Stop[]) {
    setStops(next);
    setServerErrors(NO_ERRORS);
    setSavedMsg(null);
  }

  const sensors = useSensors(useSensor(PointerSensor, { activationConstraint: { distance: 4 } }), useSensor(KeyboardSensor, { coordinateGetter: sortableKeyboardCoordinates }));

  function onDragEnd(e: DragEndEvent) {
    if (!e.over || e.active.id === e.over.id) return;
    edit((prev) => {
      const from = prev.findIndex((x) => x.key === e.active.id);
      const to = prev.findIndex((x) => x.key === e.over!.id);
      return from < 0 || to < 0 ? prev : arrayMove(prev, from, to);
    });
  }

  function addPlace(p: Place) {
    edit((prev) => [
      ...prev,
      {
        key: crypto.randomUUID(),
        placeId: p.id,
        nameEn: p.nameEn,
        nameAm: p.nameAm,
        type: p.type,
        location: p.location,
        // The API refuses pickup at a place that does not allow it or has not passed the compliance check.
        pickupAllowed: p.pickupAllowed && !!p.complianceCheckedAt,
        dropoffAllowed: p.dropoffAllowed,
      },
    ]);
  }

  function save() {
    startSave(async () => {
      const res = await saveRouteVersionAction(route.id, inputs);
      if (res.ok) setSavedMsg(res.data.version != null ? s.saved(res.data.version) : null);
      else setServerErrors(mapServerErrors(res.fieldErrors, res.message));
    });
  }

  const existing = useMemo(() => new Set(stops.map((x) => x.placeId)), [stops]);

  return (
    <div className="flex flex-col gap-4">
      <RouteMap stops={mapStops} line={line} straight={straight || (dirty && !livePreview?.data)} className="h-115" />

      {/* Totals */}
      <div className="flex flex-wrap items-center gap-x-5 gap-y-2 rounded-control bg-teal-bg px-3 py-2.5 text-[13px]">
        <span>
          <span className="text-muted">{t.routes.totals.distance} </span>
          <span className="font-semibold text-ink">{totals ? formatKm(totals.distanceM) : "—"}</span>
        </span>
        <span>
          <span className="text-muted">{t.routes.totals.duration} </span>
          <span className="font-semibold text-ink">{totals ? formatDuration(totals.durationS) : "—"}</span>
        </span>
        {previewPending ? (
          <span className="inline-flex items-center gap-1 text-xs text-muted">
            <Loader2 size={14} className="animate-spin" aria-hidden />
            {s.previewing}
          </span>
        ) : null}
        {totals?.source === "STRAIGHT_LINE" ? (
          <span title={t.routes.totals.straightLineHelp} className="inline-flex items-center gap-1 rounded-lg bg-amber-light px-2 py-1 text-[11px] font-semibold text-amber-dark">
            <AlertTriangle size={13} aria-hidden />
            {t.routes.totals.straightLine}
          </span>
        ) : totals?.source === "OSRM" ? (
          <span className="text-[11px] text-muted">{t.routes.totals.osrm}</span>
        ) : null}
        <span className="ml-auto text-[11px] text-muted">
          {route.currentVersion ? s.version(route.currentVersion.version, formatAddisDateTime(route.currentVersion.effectiveFrom)) : s.noVersion}
        </span>
      </div>
      {totals?.source === "STRAIGHT_LINE" ? <p className="-mt-2 text-xs text-amber-dark">{t.routes.totals.straightLineHelp}</p> : null}
      {dirty && livePreview?.error ? <p className="-mt-2 text-xs text-muted">{s.previewFailed}</p> : null}

      {/* Stops */}
      <section className="flex flex-col gap-3" aria-labelledby="stops-title">
        <div className="flex items-center justify-between gap-2">
          <h3 id="stops-title" className={cls.sectionTitle}>
            {s.title}
          </h3>
          {dirty ? <span className="rounded-lg bg-amber-light px-2 py-1 text-[11px] font-semibold text-amber-dark">{s.unsaved}</span> : null}
        </div>

        {errors.general.length ? (
          <Banner tone="danger">
            <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
            <span>{errors.general.join(" ")}</span>
          </Banner>
        ) : null}
        {savedMsg && !dirty ? (
          <Banner tone="success">
            <CheckCircle2 size={18} className="mt-px shrink-0" aria-hidden />
            <span>{savedMsg}</span>
          </Banner>
        ) : null}

        {stops.length === 0 ? (
          <div className="rounded-control border border-dashed border-line">
            <EmptyState message={s.empty} />
          </div>
        ) : (
          <DndContext id={dndId} sensors={sensors} collisionDetection={closestCenter} onDragEnd={onDragEnd}>
            <SortableContext items={stops.map((x) => x.key)} strategy={verticalListSortingStrategy}>
              <ol className="flex flex-col divide-y divide-line rounded-control border border-line">
                {stops.map((st, i) => (
                  <StopRow
                    key={st.key}
                    stop={st}
                    index={i}
                    last={i === stops.length - 1 && stops.length > 1}
                    offsetS={offsets[i]}
                    error={errors.rows[i]}
                    readOnly={readOnly}
                    onChange={(patch) => edit((prev) => prev.map((x) => (x.key === st.key ? { ...x, ...patch } : x)))}
                    onRemove={() => edit((prev) => prev.filter((x) => x.key !== st.key))}
                  />
                ))}
              </ol>
            </SortableContext>
          </DndContext>
        )}

        {!readOnly ? <PlaceSearch onPick={addPlace} existing={existing} /> : null}

        {!readOnly ? (
          <div className="flex flex-wrap items-center gap-2">
            <button type="button" onClick={save} disabled={!canSave || saving} className={cls.btnPrimary}>
              {saving ? s.saving : s.save}
            </button>
            {dirty ? (
              <button
                type="button"
                className={cls.btnSecondary}
                disabled={saving}
                onClick={() => {
                  setStops(fromRoute(route));
                  setServerErrors(NO_ERRORS);
                }}
              >
                {s.reset}
              </button>
            ) : null}
          </div>
        ) : null}
      </section>
    </div>
  );
}

function Toggle({ on, label, onClick, disabled }: { on: boolean; label: string; onClick: () => void; disabled?: boolean }) {
  return (
    <button
      type="button"
      aria-pressed={on}
      onClick={onClick}
      disabled={disabled}
      title={label}
      className={`h-6 rounded-md px-1.5 text-[11px] font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-teal disabled:cursor-not-allowed ${on ? "bg-teal text-white" : "bg-canvas text-muted hover:text-ink"}`}
    >
      {label}
    </button>
  );
}

function StopRow({
  stop,
  index,
  last,
  offsetS,
  error,
  readOnly,
  onChange,
  onRemove,
}: {
  stop: Stop;
  index: number;
  last: boolean;
  offsetS: number | null;
  error?: string;
  readOnly: boolean;
  onChange: (patch: Partial<Stop>) => void;
  onRemove: () => void;
}) {
  const { attributes, listeners, setNodeRef, setActivatorNodeRef, transform, transition, isDragging } = useSortable({ id: stop.key, disabled: readOnly });
  return (
    <li
      ref={setNodeRef}
      style={{ transform: CSS.Transform.toString(transform), transition }}
      className={`flex flex-col gap-1 bg-white px-2.5 py-2 first:rounded-t-control last:rounded-b-control ${isDragging ? "relative z-10 shadow-card" : ""} ${error ? "bg-danger-light/40" : ""}`}
    >
      <div className="flex items-center gap-2">
        <button
          type="button"
          ref={setActivatorNodeRef}
          {...attributes}
          {...listeners}
          disabled={readOnly}
          aria-label={`${s.drag}: ${stop.nameEn}`}
          className="flex size-6 shrink-0 cursor-grab touch-none items-center justify-center rounded text-muted hover:text-ink focus-visible:outline-2 focus-visible:outline-teal active:cursor-grabbing disabled:cursor-default disabled:opacity-40"
        >
          <GripVertical size={14} aria-hidden />
        </button>
        <span className={`flex size-5 shrink-0 items-center justify-center rounded-full text-[11px] font-bold ${last ? "bg-amber text-ink" : "bg-teal text-white"}`}>{index + 1}</span>
        <span className="flex min-w-0 flex-1 flex-col leading-tight">
          <span className="truncate text-[13px] font-medium text-ink">{stop.nameEn}</span>
          <span className="truncate text-[11px] text-muted">
            <span lang="am">{stop.nameAm}</span>
            <span className="tabular-nums" title={s.offsetCol}>
              {" · "}
              {offsetS != null ? formatOffset(offsetS) : "—"}
            </span>
            {stop.pickupAllowed ? <span title={t.routes.map.pickupRadius(PICKUP_RADIUS_M)}>{` · ${s.zone(PICKUP_RADIUS_M)}`}</span> : null}
          </span>
        </span>
        <span className="flex shrink-0 gap-1">
          <Toggle on={stop.pickupAllowed} label={s.pickup} disabled={readOnly} onClick={() => onChange({ pickupAllowed: !stop.pickupAllowed })} />
          <Toggle on={stop.dropoffAllowed} label={s.dropoff} disabled={readOnly} onClick={() => onChange({ dropoffAllowed: !stop.dropoffAllowed })} />
        </span>
        {!readOnly ? (
          <button type="button" onClick={onRemove} className={cls.iconBtn} aria-label={`${t.common.remove} ${stop.nameEn}`}>
            <X size={14} aria-hidden />
          </button>
        ) : null}
      </div>
      {error ? (
        <p role="alert" className="pl-13 text-xs font-medium text-danger">
          {error}
        </p>
      ) : null}
    </li>
  );
}
