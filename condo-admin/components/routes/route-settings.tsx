"use client";

import { AlertCircle, CheckCircle2, Pause, Play, Power } from "lucide-react";
import Link from "next/link";
import { useActionState, useState, useTransition } from "react";

import { Banner, cls, StatusBadge } from "@/components/ui";
import { setReverseRouteAction, setRouteStatusAction, updateRouteDetailsAction, type ActionResult } from "@/lib/actions/routes";
import type { DirectionType, RouteDetail, RouteStatus, RouteSummary } from "@/lib/api-types";
import { DIRECTION_LABEL, t } from "@/lib/strings";

import { describedBy, Field } from "./field";

const st = t.routes.settings;

function Result({ state, success }: { state: ActionResult | null; success: string }) {
  if (!state) return null;
  return state.ok ? (
    <Banner tone="success">
      <CheckCircle2 size={16} className="mt-px shrink-0" aria-hidden />
      <span>{success}</span>
    </Banner>
  ) : (
    <Banner tone="danger">
      <AlertCircle size={16} className="mt-px shrink-0" aria-hidden />
      <span>{state.message}</span>
    </Banner>
  );
}

/** Code (read-only), names and direction → PATCH /admin/v1/routes/{id}. */
export function RouteDetailsForm({ route }: { route: RouteDetail }) {
  const [state, action, pending] = useActionState<ActionResult | null, FormData>(updateRouteDetailsAction.bind(null, route.id), null);
  const [v, setV] = useState({ nameEn: route.nameEn, nameAm: route.nameAm, directionType: route.directionType as string });
  const fe = state && !state.ok ? (state.fieldErrors ?? {}) : {};
  const changed = v.nameEn !== route.nameEn || v.nameAm !== route.nameAm || v.directionType !== route.directionType;
  const readOnly = route.status === "RETIRED";

  return (
    <form action={action} className="flex flex-col gap-3">
      <div className="grid grid-cols-[90px_1fr] gap-2.5">
        <Field id="route-code" label={st.code}>
          <input id="route-code" value={route.code} readOnly className={`${cls.input} bg-canvas`} />
        </Field>
        <Field id="route-direction" label={st.direction} error={fe.directionType}>
          <select
            id="route-direction"
            name="directionType"
            value={v.directionType}
            disabled={readOnly}
            onChange={(e) => setV({ ...v, directionType: e.target.value })}
            className={cls.input}
          >
            {(Object.keys(DIRECTION_LABEL) as DirectionType[]).map((d) => (
              <option key={d} value={d}>
                {DIRECTION_LABEL[d]}
              </option>
            ))}
          </select>
        </Field>
      </div>
      <Field id="route-name-en" label={st.nameEn} error={fe.nameEn}>
        <input
          id="route-name-en"
          name="nameEn"
          value={v.nameEn}
          disabled={readOnly}
          onChange={(e) => setV({ ...v, nameEn: e.target.value })}
          required
          className={cls.input}
          aria-invalid={!!fe.nameEn || undefined}
          aria-describedby={describedBy("route-name-en", fe.nameEn)}
        />
      </Field>
      <Field id="route-name-am" label={st.nameAm} error={fe.nameAm}>
        <input
          id="route-name-am"
          name="nameAm"
          lang="am"
          value={v.nameAm}
          disabled={readOnly}
          onChange={(e) => setV({ ...v, nameAm: e.target.value })}
          required
          className={cls.input}
          aria-invalid={!!fe.nameAm || undefined}
          aria-describedby={describedBy("route-name-am", fe.nameAm)}
        />
      </Field>
      {!readOnly ? (
        <div>
          <button type="submit" disabled={!changed || pending} className={cls.btnSecondary}>
            {pending ? t.common.saving : st.save}
          </button>
        </div>
      ) : null}
      {state && !(state.ok === false && state.fieldErrors) ? <Result state={state} success={st.saved} /> : null}
    </form>
  );
}

/** Activate / Pause / Resume / Retire → PATCH status. Retire asks for confirmation first. */
export function RouteStatusActions({ route }: { route: RouteDetail }) {
  const [pending, start] = useTransition();
  const [confirmRetire, setConfirmRetire] = useState(false);
  const [result, setResult] = useState<ActionResult | null>(null);
  const s = t.routes.status;

  function go(status: RouteStatus) {
    setConfirmRetire(false);
    start(async () => setResult(await setRouteStatusAction(route.id, status)));
  }

  if (route.status === "RETIRED") return null;
  const noVersion = !route.currentVersion;

  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap gap-2">
        {route.status === "DRAFT" || route.status === "PAUSED" ? (
          <button type="button" className={cls.btnSecondary} disabled={pending || noVersion} onClick={() => go("ACTIVE")} title={noVersion ? s.needsVersion : undefined}>
            <Play size={14} aria-hidden />
            {route.status === "DRAFT" ? s.activate : s.resume}
          </button>
        ) : null}
        {route.status === "ACTIVE" ? (
          <button type="button" className={cls.btnSecondary} disabled={pending} onClick={() => go("PAUSED")}>
            <Pause size={14} aria-hidden />
            {s.pause}
          </button>
        ) : null}
        {!confirmRetire ? (
          <button type="button" className={cls.btnDanger} disabled={pending} onClick={() => setConfirmRetire(true)}>
            <Power size={14} aria-hidden />
            {s.retire}
          </button>
        ) : null}
      </div>
      {noVersion && route.status === "DRAFT" ? <p className="text-xs text-muted">{s.needsVersion}</p> : null}
      {confirmRetire ? (
        <div role="alertdialog" aria-label={s.retire} className="flex flex-col gap-2 rounded-control border border-danger/30 bg-danger-light p-3">
          <p className="text-xs font-medium text-danger">{s.confirmRetire}</p>
          <div className="flex gap-2">
            <button type="button" className={cls.btnDanger} disabled={pending} onClick={() => go("RETIRED")}>
              {s.retire}
            </button>
            <button type="button" className={cls.btnSecondary} onClick={() => setConfirmRetire(false)}>
              {t.common.cancel}
            </button>
          </div>
        </div>
      ) : null}
      {result && !result.ok ? <Result state={result} success="" /> : null}
    </div>
  );
}

/** Return-route link → PUT /admin/v1/routes/{id}/reverse. */
export function ReverseRouteForm({ route, routes }: { route: RouteDetail; routes: RouteSummary[] }) {
  const [state, action, pending] = useActionState<ActionResult | null, FormData>(setReverseRouteAction.bind(null, route.id), null);
  const [value, setValue] = useState(route.reverseRouteId ?? "");
  const options = routes.filter((r) => r.id !== route.id && (r.status !== "RETIRED" || r.id === route.reverseRouteId));
  const linked = routes.find((r) => r.id === route.reverseRouteId);
  const r = t.routes.reverse;

  return (
    <form action={action} className="flex flex-col gap-2.5">
      <p className="text-xs text-muted">{r.help}</p>
      <div className="flex gap-2">
        <label htmlFor="reverse-route" className="sr-only">
          {r.select}
        </label>
        <select id="reverse-route" name="reverseRouteId" value={value} onChange={(e) => setValue(e.target.value)} disabled={route.status === "RETIRED"} className={cls.input}>
          <option value="">{t.common.none}</option>
          {options.map((o) => (
            <option key={o.id} value={o.id}>
              {o.code} · {o.nameEn}
            </option>
          ))}
        </select>
        <button type="submit" disabled={pending || value === (route.reverseRouteId ?? "") || route.status === "RETIRED"} className={`${cls.btnSecondary} h-10`}>
          {pending ? t.common.saving : r.save}
        </button>
      </div>
      {linked ? (
        <Link href={`/routes/${encodeURIComponent(linked.id)}`} className="inline-flex items-center gap-2 text-xs font-semibold text-teal hover:text-teal-dark">
          {linked.code} · {linked.nameEn}
          <StatusBadge status={linked.status} />
        </Link>
      ) : null}
      <Result state={state} success={r.saved} />
    </form>
  );
}
