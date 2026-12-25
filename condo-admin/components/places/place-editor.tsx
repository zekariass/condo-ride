"use client";

import { AlertCircle, CheckCircle2 } from "lucide-react";
import { useState, useTransition } from "react";

import { describedBy, Field } from "@/components/routes/field";
import { Banner, Card, cls } from "@/components/ui";
import { createPlaceAction, updatePlaceAction, type PlaceInput } from "@/lib/actions/places";
import type { ActionError } from "@/lib/api";
import type { LatLng, Place, PlaceAlias, PlacePatch, PlaceStatus, PlaceType } from "@/lib/api-types";
import { PLACE_STATUS_LABEL, PLACE_TYPE_LABEL, t } from "@/lib/strings";

import { AliasesEditor } from "./aliases-editor";
import { LocationPicker } from "./location-picker";
import { pickupState } from "./place-badges";

type Props =
  | { mode: "create"; communities: { id: string; name: string }[]; initialName?: string }
  | { mode: "edit"; place: Place; communities: { id: string; name: string }[] };

type Values = Omit<PlaceInput, "lat" | "lng" | "dropoffAllowed"> & { lat: string; lng: string };
type Errors = Partial<Record<keyof Values | "location" | "general", string>>;

const TYPES = Object.keys(PLACE_TYPE_LABEL) as PlaceType[];
const STATUSES = Object.keys(PLACE_STATUS_LABEL) as PlaceStatus[];
const NAME = /^[^<>\p{Cc}]*$/u;

function fromPlace(p: Place | null, name = ""): Values {
  return {
    type: p?.type ?? "STOP",
    communityId: p?.communityId ?? "",
    status: p?.status ?? "ACTIVE",
    nameEn: p?.nameEn ?? name,
    nameAm: p?.nameAm ?? "",
    instructionsEn: p?.instructionsEn ?? "",
    instructionsAm: p?.instructionsAm ?? "",
    subcity: p?.subcity ?? "",
    woreda: p?.woreda ?? "",
    lat: p ? String(p.location.lat) : "",
    lng: p ? String(p.location.lng) : "",
  };
}

function parseLocation(v: Values): LatLng | null {
  if (!v.lat.trim() || !v.lng.trim()) return null;
  const lat = Number(v.lat);
  const lng = Number(v.lng);
  if (!Number.isFinite(lat) || !Number.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) return null;
  return { lat, lng };
}

function validate(v: Values): Errors {
  const e: Errors = {};
  const d = t.places.details;
  for (const key of ["nameEn", "nameAm"] as const) {
    if (!v[key].trim()) e[key] = d.required;
    else if (v[key].trim().length > 120) e[key] = d.tooLong(120);
    else if (!NAME.test(v[key])) e[key] = d.noAngle;
  }
  for (const key of ["subcity", "woreda"] as const) {
    if (v[key].trim().length > 120) e[key] = d.tooLong(120);
    else if (!NAME.test(v[key])) e[key] = d.noAngle;
  }
  for (const key of ["instructionsEn", "instructionsAm"] as const) {
    if (v[key].length > 500) e[key] = d.tooLong(500);
    else if (/[<>]/.test(v[key])) e[key] = d.noAngle;
  }
  if (!v.lat.trim() && !v.lng.trim()) e.location = t.places.location.required;
  else if (!parseLocation(v)) e.location = t.places.location.invalid;
  return e;
}

/** Backend field names → form fields (`location.lat` belongs to the location). */
function serverErrors(err: ActionError): Errors {
  const out: Errors = {};
  for (const [field, message] of Object.entries(err.fieldErrors ?? {})) {
    const key = field.startsWith("location") ? "location" : field;
    if (key in fromPlace(null) || key === "location") out[key as keyof Errors] ??= message;
    else out.general ??= message;
  }
  // 409 INVALID_STATE on a place (e.g. suspending one an active route uses) carries a detail meant for staff.
  if (!err.fieldErrors) out.general = err.detail ?? err.message;
  return out;
}

function patchFor(place: Place, v: Values): PlacePatch {
  const base = fromPlace(place);
  const patch: PlacePatch = {};
  if (v.type !== base.type) patch.type = v.type;
  if (v.status !== base.status) patch.status = v.status;
  if (v.communityId && v.communityId !== base.communityId) patch.communityId = v.communityId;
  for (const key of ["nameEn", "nameAm", "instructionsEn", "instructionsAm", "subcity", "woreda"] as const) {
    if (v[key].trim() !== base[key].trim()) patch[key] = v[key].trim();
  }
  const loc = parseLocation(v);
  if (loc && (Math.abs(loc.lat - place.location.lat) > 1e-7 || Math.abs(loc.lng - place.location.lng) > 1e-7)) patch.location = loc;
  return patch;
}

/**
 * A04a details + location (Figma A04a, 50:64). Create sends everything (pickup always off); edit sends only the
 * changed fields. After a save the server re-renders and the new place becomes the baseline.
 */
export function PlaceEditor(props: Props) {
  const place = props.mode === "edit" ? props.place : null;
  const d = t.places.details;
  const loc = t.places.location;
  const [values, setValues] = useState<Values>(() => fromPlace(place, props.mode === "create" ? props.initialName : ""));
  const [baseline, setBaseline] = useState(() => JSON.stringify(fromPlace(place)));
  const [aliases, setAliases] = useState<PlaceAlias[]>([]);
  const [errors, setErrors] = useState<Errors>({});
  const [touched, setTouched] = useState(false);
  const [saved, setSaved] = useState(false);
  const [pending, start] = useTransition();

  // A refreshed place whose editable fields changed (after our save) becomes the new baseline. Refreshes from the
  // pickup or alias panels leave these fields alone, so unsaved edits survive them.
  const signature = JSON.stringify(fromPlace(place));
  if (place && signature !== baseline) {
    setBaseline(signature);
    setValues(fromPlace(place));
  }

  const clientErrors = validate(values);
  const shown: Errors = { ...(touched ? clientErrors : {}), ...errors };
  const patch = place ? patchFor(place, values) : null;
  const dirty = place ? Object.keys(patch!).length > 0 : true;
  const location = parseLocation(values);
  const moved = !!(place && patch?.location);

  function set<K extends keyof Values>(key: K, value: Values[K]) {
    setValues((prev) => ({ ...prev, [key]: value }));
    setErrors((prev) => ({ ...prev, [key]: undefined, general: undefined, ...(key === "lat" || key === "lng" ? { location: undefined } : {}) }));
    setSaved(false);
  }

  function setLocation(next: LatLng) {
    setValues((prev) => ({ ...prev, lat: String(next.lat), lng: String(next.lng) }));
    setErrors((prev) => ({ ...prev, location: undefined, general: undefined }));
    setSaved(false);
  }

  function submit(e: React.FormEvent) {
    e.preventDefault();
    setTouched(true);
    if (Object.keys(clientErrors).length) return;
    start(async () => {
      if (props.mode === "create") {
        const res = await createPlaceAction({ ...values, lat: location!.lat, lng: location!.lng, dropoffAllowed: true }, aliases.filter((a) => a.alias.trim()));
        if (res && !res.ok) setErrors(serverErrors(res));
        return;
      }
      if (!place || !dirty) return;
      const res = await updatePlaceAction(place.id, patch!);
      if (res.ok) {
        setErrors({});
        setTouched(false);
        setSaved(true);
      } else setErrors(serverErrors(res));
    });
  }

  const input = (key: keyof Values) => ({
    id: `place-${key}`,
    name: key,
    value: values[key],
    onChange: (e: { target: { value: string } }) => set(key, e.target.value as never),
    "aria-invalid": !!shown[key] || undefined,
    "aria-describedby": describedBy(`place-${key}`, shown[key]),
  });

  const locked = !!place?.communityId;

  return (
    <form onSubmit={submit} noValidate className="flex min-w-0 flex-1 flex-col gap-4 xl:flex-row xl:items-start">
      <Card className="flex w-full flex-col gap-3.5 p-5 xl:w-95 xl:shrink-0">
        <h2 className="text-base font-bold">{d.title}</h2>
        {shown.general ? (
          <Banner tone="danger">
            <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
            <span>{shown.general}</span>
          </Banner>
        ) : null}
        <fieldset className="flex flex-col gap-1.5">
          <legend className={`${cls.label} mb-1.5`}>{d.type}</legend>
          <div className="grid grid-cols-4 gap-1 rounded-control bg-canvas p-1">
            {TYPES.map((ty) => (
              <label key={ty} className={`cursor-pointer rounded-lg py-1.5 text-center text-xs font-semibold has-focus-visible:outline-2 has-focus-visible:outline-teal ${values.type === ty ? "bg-white text-ink shadow-card" : "text-muted hover:text-ink"}`}>
                <input type="radio" name="type" value={ty} checked={values.type === ty} onChange={() => set("type", ty)} className="sr-only" />
                {PLACE_TYPE_LABEL[ty]}
              </label>
            ))}
          </div>
        </fieldset>
        <div className="grid grid-cols-2 gap-3">
          <Field id="place-communityId" label={d.community} error={shown.communityId} hint={locked ? d.communityLocked : undefined}>
            <select {...input("communityId")} className={cls.input}>
              <option value="" disabled={locked}>
                {d.cityWide}
              </option>
              {props.communities.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </select>
          </Field>
          <Field id="place-status" label={d.status} error={shown.status}>
            <select {...input("status")} className={cls.input}>
              {STATUSES.map((s) => (
                <option key={s} value={s}>
                  {PLACE_STATUS_LABEL[s]}
                </option>
              ))}
            </select>
          </Field>
        </div>
        <Field id="place-nameEn" label={d.nameEn} error={shown.nameEn}>
          <input {...input("nameEn")} maxLength={120} required autoComplete="off" className={cls.input} />
        </Field>
        <Field id="place-nameAm" label={d.nameAm} error={shown.nameAm}>
          <input {...input("nameAm")} maxLength={120} required lang="am" autoComplete="off" className={cls.input} />
        </Field>
        <Field id="place-instructionsEn" label={d.instructionsEn} error={shown.instructionsEn} hint={d.instructionsHint}>
          <textarea {...input("instructionsEn")} rows={2} maxLength={500} placeholder={d.optional} className={`${cls.input} h-auto py-2`} />
        </Field>
        <Field id="place-instructionsAm" label={d.instructionsAm} error={shown.instructionsAm}>
          <textarea {...input("instructionsAm")} rows={2} maxLength={500} lang="am" placeholder={d.optional} className={`${cls.input} h-auto py-2`} />
        </Field>
        <div className="grid grid-cols-2 gap-3">
          <Field id="place-subcity" label={d.subcity} error={shown.subcity}>
            <input {...input("subcity")} maxLength={120} placeholder={d.optional} className={cls.input} />
          </Field>
          <Field id="place-woreda" label={d.woreda} error={shown.woreda}>
            <input {...input("woreda")} maxLength={120} placeholder={d.optional} className={cls.input} />
          </Field>
        </div>
        {props.mode === "create" ? (
          <>
            <AliasesEditor mode="local" value={aliases} onChange={setAliases} />
            <p className="rounded-control bg-amber-light px-3 py-2 text-xs text-amber-dark">{d.createHint}</p>
          </>
        ) : null}
        <p className="text-[11px] text-muted">{d.audit}</p>
        <div className="flex flex-wrap items-center gap-2 border-t border-line pt-3.5">
          <button type="submit" disabled={pending || (place ? !dirty : false)} className={cls.btnPrimary}>
            {pending ? (props.mode === "create" ? d.creating : t.common.saving) : props.mode === "create" ? d.create : d.save}
          </button>
          {place && dirty ? (
            <button type="button" onClick={() => (setValues(fromPlace(place)), setErrors({}), setTouched(false))} className={`${cls.btnSecondary} h-10 text-[13px]`}>
              {d.discard}
            </button>
          ) : null}
          {place && dirty ? <span className="rounded-lg bg-amber-light px-2 py-1 text-[11px] font-semibold text-amber-dark">{d.unsaved}</span> : null}
          {saved && !dirty ? (
            <span role="status" className="inline-flex items-center gap-1 text-xs font-semibold text-success">
              <CheckCircle2 size={14} aria-hidden />
              {d.saved}
            </span>
          ) : null}
        </div>
      </Card>

      <Card className="flex min-w-0 flex-1 flex-col gap-2.5 p-3">
        <div className="flex items-center gap-2">
          <h2 className="flex-1 text-[15px] font-bold">{loc.title}</h2>
          {moved ? <span className="rounded-lg bg-amber-light px-2 py-1 text-[11px] font-semibold text-amber-dark">{loc.moved}</span> : null}
        </div>
        <LocationPicker value={location} onChange={setLocation} state={place ? pickupState(place) : "check"} className="h-105 xl:h-150" />
        <div className="grid grid-cols-2 gap-3">
          <Field id="place-lat" label={loc.lat}>
            <input {...input("lat")} inputMode="decimal" autoComplete="off" aria-invalid={!!shown.location || undefined} aria-describedby={shown.location ? "place-location-error" : "place-location-hint"} className={cls.input} />
          </Field>
          <Field id="place-lng" label={loc.lng}>
            <input {...input("lng")} inputMode="decimal" autoComplete="off" aria-invalid={!!shown.location || undefined} aria-describedby={shown.location ? "place-location-error" : "place-location-hint"} className={cls.input} />
          </Field>
        </div>
        {shown.location ? (
          <p id="place-location-error" className="text-xs font-medium text-danger">
            {shown.location}
          </p>
        ) : (
          <p id="place-location-hint" className="text-xs text-muted">
            {loc.hint}
          </p>
        )}
      </Card>
    </form>
  );
}
