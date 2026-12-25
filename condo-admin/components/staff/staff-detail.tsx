"use client";

import { AlertCircle, Ban, CheckCircle2, ChevronLeft, KeyRound, LogOut, ShieldOff, UserCheck } from "lucide-react";
import Link from "next/link";
import { useState, useTransition } from "react";

import { RoleNote } from "@/components/role-gate";
import { Banner, Card, cls } from "@/components/ui";
import { ActionDialog } from "@/components/verification/action-dialog";
import { Pill } from "@/components/verification/badges";
import { resetStaffPasswordAction, saveStaffRolesAction, staffActionAction } from "@/lib/actions/staff";
import type { StaffAction } from "@/lib/admin-api";
import type { ActionError } from "@/lib/api";
import type { StaffMember } from "@/lib/api-types-m2";
import { formatAddisDateTime } from "@/lib/format";
import { t } from "@/lib/strings";

import { fromDraft, RolePicker, toDraft, type RoleDraft } from "./role-picker";
import { TempPasswordDialog } from "./temp-password-dialog";

type Dialog = StaffAction | "reset-password" | null;

const sameRoles = (a: RoleDraft, b: RoleDraft) => JSON.stringify(fromDraft(a)) === JSON.stringify(fromDraft(b));

/**
 * A06a · staff detail (Figma 64:64; own account and last admin 65:160). Nobody changes their own roles, disables
 * themselves or resets their own credentials here (the API answers 409), so those controls are off on your own
 * account. Role changes, disabling and resets sign the person out everywhere.
 */
export function StaffDetail({ member, isSelf, communities }: { member: StaffMember; isSelf: boolean; communities: { id: string; name: string }[] }) {
  const s = t.staffAdmin;
  const a = s.actions;
  const base = toDraft(member.roles);
  const [roles, setRoles] = useState(base);
  const [shownBase, setShownBase] = useState(member.roles);
  const [rolesError, setRolesError] = useState<ActionError | null>(null);
  const [saved, setSaved] = useState<string | null>(null);
  const [saving, startSave] = useTransition();
  const [dialog, setDialog] = useState<Dialog>(null);
  const [temp, setTemp] = useState<{ name: string; password: string; reset: boolean } | null>(null);

  // New data from the server (after a save elsewhere or a refresh) replaces the draft.
  if (member.roles !== shownBase) {
    setShownBase(member.roles);
    setRoles(toDraft(member.roles));
  }
  const dirty = !sameRoles(roles, base);

  function save() {
    setRolesError(null);
    setSaved(null);
    startSave(async () => {
      const res = await saveStaffRolesAction(member.id, fromDraft(roles));
      if (res.ok) setSaved(s.rolesSaved);
      else setRolesError(res);
    });
  }

  const run = (action: StaffAction, done?: string) => async () => {
    const res = await staffActionAction(member.id, action);
    if (res.ok && done) setSaved(done);
    return res;
  };

  const security: { key: Exclude<Dialog, null>; title: string; sub: string; button: string; icon: React.ReactNode; danger?: boolean }[] = [
    { key: "revoke-sessions", title: a.revoke.title, sub: a.revoke.sub, button: a.revoke.button, icon: <LogOut size={14} aria-hidden /> },
    { key: "reset-mfa", title: a.resetMfa.title, sub: a.resetMfa.sub, button: a.resetMfa.button, icon: <ShieldOff size={14} aria-hidden /> },
    { key: "reset-password", title: a.resetPassword.title, sub: a.resetPassword.sub, button: a.resetPassword.button, icon: <KeyRound size={14} aria-hidden /> },
    member.status === "ACTIVE"
      ? { key: "disable", title: a.disable.title, sub: a.disable.sub, button: a.disable.button, icon: <Ban size={14} aria-hidden />, danger: true }
      : { key: "enable", title: a.enable.title, sub: a.enable.sub, button: a.enable.button, icon: <UserCheck size={14} aria-hidden /> },
  ];

  const confirmTitle: Record<Exclude<Dialog, null>, string> = {
    "revoke-sessions": s.confirm.revoke(member.fullName),
    "reset-mfa": s.confirm.resetMfa(member.fullName),
    "reset-password": s.confirm.resetPassword(member.fullName),
    disable: s.confirm.disable(member.fullName),
    enable: s.confirm.enable(member.fullName),
  };
  const rolesProblem = rolesError ? (rolesError.detail ?? Object.values(rolesError.fieldErrors ?? {})[0] ?? rolesError.message) : null;

  return (
    <section className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <nav aria-label="Breadcrumb" className="flex items-center gap-1 text-xs font-semibold text-teal">
          <ChevronLeft size={14} aria-hidden />
          <Link href="/settings" className="hover:text-teal-dark">
            {s.breadcrumb}
          </Link>
          <span className="text-muted">›</span>
          <Link href="/settings/staff" className="hover:text-teal-dark">
            {s.title}
          </Link>
        </nav>
        <div className="flex flex-wrap items-center gap-2">
          <h1 className="text-2xl font-bold tracking-tight">{member.fullName}</h1>
          {member.status === "ACTIVE" ? <Pill tone="success">{s.active}</Pill> : <Pill tone="danger">{s.disabled}</Pill>}
          {isSelf ? <Pill tone="info" dot={false}>{s.you}</Pill> : null}
        </div>
        <p className="text-[13px] text-muted">{member.email}</p>
      </header>

      {isSelf ? <RoleNote title={s.ownTitle} body={s.ownBody} /> : null}
      {saved ? (
        <Banner tone="success">
          <CheckCircle2 size={18} className="mt-px shrink-0" aria-hidden />
          <span>{saved}</span>
        </Banner>
      ) : null}

      <div className="flex flex-col gap-4 xl:flex-row xl:items-start">
        <Card className="flex min-w-0 flex-1 flex-col gap-3 p-4">
          <div className="flex flex-col gap-0.5">
            <h2 className={cls.sectionTitle}>{s.roles}</h2>
            <p className="text-xs text-muted">{s.rolesHint}</p>
          </div>
          <RolePicker value={roles} onChange={setRoles} communities={communities} disabled={isSelf || saving} idPrefix="role" />
          {rolesProblem ? (
            <Banner tone="danger">
              <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
              <span>{rolesProblem}</span>
            </Banner>
          ) : null}
          <div className="flex flex-wrap items-center justify-end gap-2 border-t border-line pt-3">
            <span className="mr-auto text-xs text-muted">{s.savesSignOut(member.fullName)}</span>
            <button type="button" onClick={() => setRoles(base)} disabled={!dirty || saving} className={`${cls.btnSecondary} h-10 text-[13px]`}>
              {s.discard}
            </button>
            <button type="button" onClick={save} disabled={isSelf || !dirty || saving} className={cls.btnPrimary}>
              {saving ? t.common.saving : s.saveRoles}
            </button>
          </div>
        </Card>

        <div className="flex w-full shrink-0 flex-col gap-4 xl:w-90">
          <Card className="flex flex-col gap-3 p-4">
            <h2 className={cls.sectionTitle}>{s.account}</h2>
            <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-2 text-[13px]">
              <dt className="text-muted">{s.field.email}</dt>
              <dd className="break-all">{member.email}</dd>
              <dt className="text-muted">{s.field.status}</dt>
              <dd>{member.status === "ACTIVE" ? s.active : s.disabled}</dd>
              <dt className="text-muted">{s.field.mfa}</dt>
              <dd>{member.mfaEnrolled ? s.mfaSet : s.mfaNotSet}</dd>
              <dt className="text-muted">{s.field.lastSignIn}</dt>
              <dd>{member.lastSignedInAt ? formatAddisDateTime(member.lastSignedInAt) : s.never}</dd>
            </dl>
          </Card>
          <Card className="flex flex-col gap-1 p-4">
            <h2 className={`${cls.sectionTitle} mb-1`}>{s.security}</h2>
            <ul className="flex flex-col divide-y divide-line">
              {security.map((row) => (
                <li key={row.key} className="flex items-center gap-3 py-2.5">
                  <span className="flex min-w-0 flex-1 flex-col">
                    <span className="text-[13px] font-semibold">{row.title}</span>
                    <span className="text-xs text-muted">{row.sub}</span>
                  </span>
                  <button
                    type="button"
                    onClick={() => setDialog(row.key)}
                    disabled={isSelf && row.key !== "revoke-sessions"}
                    className={row.danger ? cls.btnDanger : cls.btnSecondary}
                  >
                    {row.icon}
                    {row.button}
                  </button>
                </li>
              ))}
            </ul>
          </Card>
        </div>
      </div>

      {(["revoke-sessions", "reset-mfa", "disable", "enable"] as const).map((key) => (
        <ActionDialog
          key={key}
          open={dialog === key}
          onClose={() => setDialog(null)}
          id={`dlg-${key}`}
          tone={key === "disable" ? "danger" : "primary"}
          title={confirmTitle[key]}
          body={key === "enable" ? a.enable.sub : `${security.find((r) => r.key === key)?.sub ?? ""} ${key === "revoke-sessions" ? "" : s.confirm.signsOut}`.trim()}
          confirmLabel={security.find((r) => r.key === key)?.button ?? a.enable.button}
          onConfirm={run(key, key === "revoke-sessions" ? a.revoke.done : key === "reset-mfa" ? a.resetMfa.done : key === "disable" ? a.disable.done : a.enable.done)}
        />
      ))}
      <ActionDialog
        open={dialog === "reset-password"}
        onClose={() => setDialog(null)}
        id="dlg-reset-password"
        title={confirmTitle["reset-password"]}
        body={`${a.resetPassword.sub} ${s.confirm.signsOut}`}
        confirmLabel={a.resetPassword.button}
        onConfirm={async () => {
          const res = await resetStaffPasswordAction(member.id);
          if (!res.ok) return res;
          setTemp({ name: member.fullName, password: res.data.temporaryPassword, reset: true });
          return { ok: true };
        }}
      />
      <TempPasswordDialog shown={temp} onDone={() => setTemp(null)} />
    </section>
  );
}
