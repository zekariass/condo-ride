"use client";

import { AlertCircle, ChevronRight, Search, UserPlus } from "lucide-react";
import Link from "next/link";
import { useState, useTransition } from "react";

import { Modal } from "@/components/modal";
import { describedBy } from "@/components/routes/field";
import { Banner, Card, cls, EmptyState } from "@/components/ui";
import { Pill } from "@/components/verification/badges";
import { createStaffAction } from "@/lib/actions/staff";
import type { ActionError } from "@/lib/api";
import type { StaffMember } from "@/lib/api-types-m2";
import { formatAddisDateTime } from "@/lib/format";
import { ROLE_LABEL } from "@/lib/roles";
import { t } from "@/lib/strings";

import { fromDraft, RolePicker, toDraft } from "./role-picker";
import { TempPasswordDialog } from "./temp-password-dialog";

type Community = { id: string; name: string };

/** A06 · Staff (Figma 63:64): filter pills with counts from the full list, search, table, "Add staff member". */
export function StaffDirectory({ staff, meId, communities }: { staff: StaffMember[]; meId: string; communities: Community[] }) {
  const s = t.staffAdmin;
  const [filter, setFilter] = useState<"all" | "ACTIVE" | "DISABLED">("all");
  const [query, setQuery] = useState("");
  const [adding, setAdding] = useState(false);
  const [shown, setShown] = useState<{ name: string; password: string; reset: boolean } | null>(null);
  const q = query.trim().toLowerCase();
  const list = staff.filter((m) => (filter === "all" || m.status === filter) && (!q || m.fullName.toLowerCase().includes(q) || m.email.toLowerCase().includes(q)));
  const count = (f: "ACTIVE" | "DISABLED") => staff.filter((m) => m.status === f).length;
  const communityName = (id?: string | null) => communities.find((c) => c.id === id)?.name ?? id ?? "";

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-1.5" role="group" aria-label={s.title}>
          {(
            [
              ["all", s.all, staff.length],
              ["ACTIVE", s.active, count("ACTIVE")],
              ["DISABLED", s.disabled, count("DISABLED")],
            ] as const
          ).map(([value, label, n]) => (
            <button
              key={value}
              type="button"
              aria-pressed={filter === value}
              onClick={() => setFilter(value)}
              className={`inline-flex h-8 items-center gap-1.5 rounded-full border px-3 text-xs font-semibold transition-colors ${
                filter === value ? "border-teal bg-teal text-white" : "border-line bg-white text-ink hover:bg-canvas"
              }`}
            >
              {label}
              <span className={`rounded-full px-1.5 py-0.5 text-[10px] leading-none ${filter === value ? "bg-white/20" : "bg-canvas text-muted"}`}>{n}</span>
            </button>
          ))}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative w-72">
            <label htmlFor="staff-query" className="sr-only">
              {s.search}
            </label>
            <Search size={16} className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-muted" aria-hidden />
            <input id="staff-query" type="search" value={query} onChange={(e) => setQuery(e.target.value)} placeholder={s.search} className={`${cls.input} pl-9`} />
          </div>
          <button type="button" onClick={() => setAdding(true)} className={cls.btnPrimary}>
            <UserPlus size={16} aria-hidden />
            {s.add}
          </button>
        </div>
      </div>
      <Card className="overflow-hidden">
        {list.length === 0 ? (
          <EmptyState message={s.empty} />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-[13px]">
              <thead className="border-b border-line bg-canvas/60 text-[11px] font-semibold tracking-wide text-muted uppercase">
                <tr>
                  <th className="px-4 py-2.5">{s.col.name}</th>
                  <th className="px-4 py-2.5">{s.col.email}</th>
                  <th className="px-4 py-2.5">{s.col.roles}</th>
                  <th className="px-4 py-2.5">{s.col.mfa}</th>
                  <th className="px-4 py-2.5">{s.col.status}</th>
                  <th className="px-4 py-2.5">{s.col.lastSignIn}</th>
                  <th className="w-8 px-2" aria-hidden />
                </tr>
              </thead>
              <tbody>
                {list.map((m) => (
                  <tr key={m.id} className="border-b border-line last:border-0 hover:bg-canvas/50">
                    <td className="px-4 py-3">
                      <Link href={`/settings/staff/${m.id}`} className="inline-flex items-center gap-2 font-semibold hover:text-teal-dark">
                        {m.fullName}
                        {m.id === meId ? <Pill tone="info" dot={false}>{s.you}</Pill> : null}
                      </Link>
                    </td>
                    <td className="px-4 py-3 text-muted">{m.email}</td>
                    <td className="px-4 py-3">
                      <span className="flex flex-wrap gap-1">
                        {m.roles.length ? (
                          m.roles.map((r) => (
                            <Pill key={`${r.role}-${r.scopeId ?? ""}`} tone="muted" dot={false}>
                              {ROLE_LABEL[r.role]}
                              {r.scopeType === "COMMUNITY" ? ` · ${communityName(r.scopeId)}` : ""}
                            </Pill>
                          ))
                        ) : (
                          <span className="text-muted">{s.noRole}</span>
                        )}
                      </span>
                    </td>
                    <td className="px-4 py-3">{m.mfaEnrolled ? <Pill tone="success">{s.mfaSet}</Pill> : <Pill tone="warning">{s.mfaNotSet}</Pill>}</td>
                    <td className="px-4 py-3">{m.status === "ACTIVE" ? <Pill tone="success">{s.active}</Pill> : <Pill tone="danger">{s.disabled}</Pill>}</td>
                    <td className="px-4 py-3 whitespace-nowrap text-muted">{m.lastSignedInAt ? formatAddisDateTime(m.lastSignedInAt) : s.never}</td>
                    <td className="px-2 text-muted">
                      <ChevronRight size={16} aria-hidden />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <p className="border-t border-line px-4 py-3 text-xs text-muted">{s.footer}</p>
      </Card>

      <Modal open={adding} onClose={() => setAdding(false)} labelledBy="add-staff-title" className="w-[min(40rem,calc(100vw-2rem))] p-6">
        <AddStaffForm
          communities={communities}
          onCancel={() => setAdding(false)}
          onCreated={(name, password) => {
            setAdding(false);
            setShown({ name, password, reset: false });
          }}
        />
      </Modal>
      <TempPasswordDialog shown={shown} onDone={() => setShown(null)} />
    </div>
  );
}

/** A06c · add staff member (Figma 65:109). */
function AddStaffForm({ communities, onCancel, onCreated }: { communities: Community[]; onCancel: () => void; onCreated: (name: string, password: string) => void }) {
  const c = t.staffAdmin.create;
  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [roles, setRoles] = useState(() => toDraft([]));
  const [error, setError] = useState<ActionError | null>(null);
  const [pending, start] = useTransition();
  const fe = error?.fieldErrors ?? {};
  const rolesError = fe.roles ?? Object.entries(fe).find(([k]) => k.startsWith("roles["))?.[1];
  const other = error && !fe.fullName && !fe.email && !rolesError ? (error.detail ?? error.message) : null;

  function submit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    start(async () => {
      const res = await createStaffAction({ fullName, email, roles: fromDraft(roles) });
      if (res.ok) onCreated(res.data.staff.fullName, res.data.temporaryPassword);
      else setError(res);
    });
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-4" noValidate autoComplete="off">
      <h2 id="add-staff-title" className="text-base font-bold">
        {c.title}
      </h2>
      <div className="grid gap-3 sm:grid-cols-2">
        <div className="flex flex-col gap-1.5">
          <label htmlFor="staff-name" className={cls.label}>
            {c.fullName}
          </label>
          <input
            id="staff-name"
            value={fullName}
            onChange={(e) => setFullName(e.target.value)}
            maxLength={120}
            aria-invalid={!!fe.fullName || undefined}
            aria-describedby={describedBy("staff-name", fe.fullName)}
            className={cls.input}
            autoFocus
          />
          {fe.fullName ? (
            <p id="staff-name-error" className="text-xs font-medium text-danger">
              {fe.fullName}
            </p>
          ) : null}
        </div>
        <div className="flex flex-col gap-1.5">
          <label htmlFor="staff-email" className={cls.label}>
            {c.email}
          </label>
          <input
            id="staff-email"
            type="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            maxLength={254}
            placeholder="name@condoride.et"
            aria-invalid={!!fe.email || undefined}
            aria-describedby={describedBy("staff-email", fe.email)}
            className={cls.input}
          />
          {fe.email ? (
            <p id="staff-email-error" className="text-xs font-medium text-danger">
              {fe.email}
            </p>
          ) : null}
        </div>
      </div>
      <fieldset className="flex flex-col gap-1">
        <legend className={cls.label}>{c.roles}</legend>
        <RolePicker value={roles} onChange={setRoles} communities={communities} idPrefix="new-role" />
        {rolesError ? <p className="text-xs font-medium text-danger">{rolesError}</p> : null}
      </fieldset>
      {other ? (
        <Banner tone="danger">
          <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
          <span>{other}</span>
        </Banner>
      ) : null}
      <p className="text-xs text-muted">{c.hint}</p>
      <div className="flex justify-end gap-2">
        <button type="button" onClick={onCancel} className={`${cls.btnSecondary} h-10 text-[13px]`}>
          {t.common.cancel}
        </button>
        <button type="submit" disabled={pending} className={cls.btnPrimary}>
          {pending ? c.submitting : c.submit}
        </button>
      </div>
    </form>
  );
}
