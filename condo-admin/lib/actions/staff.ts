"use server";

import { refresh } from "next/cache";
import { redirect } from "next/navigation";

import { changeOwnPassword, createStaff, replaceStaffRoles, resetStaffPassword, staffAction, type StaffAction } from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import type { StaffRole } from "@/lib/api-types";
import type { StaffMember } from "@/lib/api-types-m2";
import { ROLE_ORDER } from "@/lib/roles";
import { clearPasswordChange } from "@/lib/session";
import { t } from "@/lib/strings";

/**
 * Server Actions for staff management (PLATFORM_ADMIN) and the signed-in person's own password.
 *
 * Temporary passwords travel only in the action's response to the dialog that shows them: they are never put in a
 * URL, cookie, log or cache, and no action that returns one redirects.
 */

export type Result<T = undefined> = ({ ok: true } & (T extends undefined ? object : { data: T })) | ActionError;

function cleanRoles(roles: StaffRole[]): StaffRole[] {
  const seen = new Set<string>();
  const out: StaffRole[] = [];
  for (const r of roles) {
    if (!ROLE_ORDER.includes(r.role)) continue;
    const scoped = r.scopeType === "COMMUNITY" && !!r.scopeId;
    const role: StaffRole = scoped ? { role: r.role, scopeType: "COMMUNITY", scopeId: r.scopeId } : { role: r.role, scopeType: "GLOBAL" };
    const key = `${role.role}:${role.scopeId ?? ""}`;
    if (!seen.has(key)) {
      seen.add(key);
      out.push(role);
    }
  }
  return out;
}

export async function createStaffAction(input: { fullName: string; email: string; roles: StaffRole[] }): Promise<Result<{ staff: StaffMember; temporaryPassword: string }>> {
  const fullName = input.fullName.trim();
  const email = input.email.trim().toLowerCase();
  const roles = cleanRoles(input.roles);
  const errors: Record<string, string> = {};
  if (!fullName) errors.fullName = t.staffAdmin.create.required;
  if (!email) errors.email = t.staffAdmin.create.required;
  if (!roles.length) errors.roles = t.staffAdmin.atLeastOneRole;
  if (Object.keys(errors).length) return { ok: false, code: "REQUIRED", message: Object.values(errors)[0], fieldErrors: errors };
  try {
    const created = await createStaff({ fullName, email, roles });
    refresh();
    return { ok: true, data: { staff: created.staff, temporaryPassword: created.temporaryPassword } };
  } catch (err) {
    return toActionError(err);
  }
}

export async function saveStaffRolesAction(staffId: string, roles: StaffRole[]): Promise<Result> {
  const clean = cleanRoles(roles);
  if (!clean.length) return { ok: false, code: "REQUIRED", message: t.staffAdmin.atLeastOneRole };
  try {
    await replaceStaffRoles(staffId, clean);
  } catch (err) {
    return toActionError(err);
  }
  refresh();
  return { ok: true };
}

const ACTIONS: StaffAction[] = ["disable", "enable", "revoke-sessions", "reset-mfa"];

export async function staffActionAction(staffId: string, action: StaffAction): Promise<Result> {
  if (!ACTIONS.includes(action)) return { ok: false, code: "INVALID", message: t.errors.unexpected };
  try {
    await staffAction(staffId, action);
  } catch (err) {
    return toActionError(err);
  }
  refresh();
  return { ok: true };
}

/** The new temporary password goes straight back to the dialog that shows it once. */
export async function resetStaffPasswordAction(staffId: string): Promise<Result<{ temporaryPassword: string }>> {
  try {
    const res = await resetStaffPassword(staffId);
    return { ok: true, data: { temporaryPassword: res.temporaryPassword } };
  } catch (err) {
    return toActionError(err);
  }
}

// ---------- own password ----------

export type PasswordFormState = ActionError | null;

const MIN_PASSWORD = 12;

/** A00d · change own password (forced while a temporary password is in use). 204 → back to the console. */
export async function changePasswordAction(_prev: PasswordFormState, form: FormData): Promise<PasswordFormState> {
  const currentPassword = String(form.get("currentPassword") ?? "");
  const newPassword = String(form.get("newPassword") ?? "");
  const confirm = String(form.get("confirmPassword") ?? "");
  const p = t.password;
  const errors: Record<string, string> = {};
  if (!currentPassword) errors.currentPassword = p.required;
  if (newPassword.length < MIN_PASSWORD) errors.newPassword = p.tooShort;
  else if (newPassword === currentPassword) errors.newPassword = p.same;
  if (!errors.newPassword && confirm !== newPassword) errors.confirmPassword = p.mismatch;
  if (Object.keys(errors).length) return { ok: false, code: "REQUIRED", message: Object.values(errors)[0], fieldErrors: errors };
  try {
    await changeOwnPassword({ currentPassword, newPassword });
  } catch (err) {
    return toActionError(err);
  }
  await clearPasswordChange();
  redirect("/");
}

/** Clears a stale "must change password" flag once the API no longer asks for it. */
export async function continueToConsole(): Promise<void> {
  await clearPasswordChange();
  redirect("/");
}
