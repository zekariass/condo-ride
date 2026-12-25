"use client";

import { AlertCircle } from "lucide-react";
import Link from "next/link";
import { useActionState, useState } from "react";

import { Banner, cls } from "@/components/ui";
import { createRouteAction, type ActionResult } from "@/lib/actions/routes";
import type { DirectionType } from "@/lib/api-types";
import { DIRECTION_LABEL, t } from "@/lib/strings";

import { describedBy, Field } from "./field";

/** "New route": code, names, origin community, direction → POST /admin/v1/routes, then open the editor. */
export function NewRouteForm({ communities }: { communities: { id: string; name: string }[] }) {
  const [state, action, pending] = useActionState<ActionResult | null, FormData>(createRouteAction, null);
  const err = state && !state.ok ? state : null;
  const fe = err?.fieldErrors ?? {};
  const c = t.routes.create;
  // Controlled: React resets uncontrolled fields after a form action, and a validation error must keep the input.
  const [v, setV] = useState({ code: "", nameEn: "", nameAm: "", directionType: "OUTBOUND", originCommunityId: communities[0]?.id ?? "" });
  const bind = (key: keyof typeof v) => ({
    name: key,
    value: v[key],
    onChange: (e: { target: { value: string } }) => setV((prev) => ({ ...prev, [key]: e.target.value })),
  });

  return (
    <form action={action} className="grid grid-cols-1 gap-4 sm:grid-cols-2">
      {err && !err.fieldErrors ? (
        <div className="sm:col-span-2">
          <Banner tone="danger">
            <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
            <span>{err.message}</span>
          </Banner>
        </div>
      ) : null}
      <Field id="code" label={c.code} error={fe.code} hint={c.codeHint}>
        <input
          id="code"
          {...bind("code")}
          required
          maxLength={20}
          autoComplete="off"
          placeholder="R-12"
          className={`${cls.input} uppercase`}
          aria-invalid={!!fe.code || undefined}
          aria-describedby={describedBy("code", fe.code, c.codeHint)}
        />
      </Field>
      <Field id="directionType" label={c.direction} error={fe.directionType}>
        <select id="directionType" {...bind("directionType")} className={cls.input} aria-invalid={!!fe.directionType || undefined}>
          {(Object.keys(DIRECTION_LABEL) as DirectionType[]).map((d) => (
            <option key={d} value={d}>
              {DIRECTION_LABEL[d]}
            </option>
          ))}
        </select>
      </Field>
      <Field id="nameEn" label={c.nameEn} error={fe.nameEn}>
        <input id="nameEn" {...bind("nameEn")} required placeholder="Ayat → Meskel Sq." className={cls.input} aria-invalid={!!fe.nameEn || undefined} aria-describedby={describedBy("nameEn", fe.nameEn)} />
      </Field>
      <Field id="nameAm" label={c.nameAm} error={fe.nameAm}>
        <input id="nameAm" {...bind("nameAm")} required lang="am" placeholder="አያት → መስቀል አደባባይ" className={cls.input} aria-invalid={!!fe.nameAm || undefined} aria-describedby={describedBy("nameAm", fe.nameAm)} />
      </Field>
      <Field id="originCommunityId" label={c.community} error={fe.originCommunityId} className="sm:col-span-2">
        <select id="originCommunityId" {...bind("originCommunityId")} required className={cls.input} aria-invalid={!!fe.originCommunityId || undefined}>
          {communities.map((x) => (
            <option key={x.id} value={x.id}>
              {x.name}
            </option>
          ))}
        </select>
      </Field>
      <div className="flex items-center gap-2 sm:col-span-2">
        <button type="submit" disabled={pending} className={cls.btnPrimary}>
          {pending ? c.submitting : c.submit}
        </button>
        <Link href="/routes" className="px-3 text-[13px] font-semibold text-muted hover:text-ink">
          {t.common.cancel}
        </Link>
      </div>
    </form>
  );
}
