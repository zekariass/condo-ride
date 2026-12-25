import "server-only";

import { cookies } from "next/headers";

import type { StaffSession } from "./api-types";
import { MFA_COOKIE, PASSWORD_CHANGE_COOKIE, SESSION_COOKIE } from "./auth-cookies";
import { SECURE_COOKIES } from "./config";

/**
 * The sign-in step between password and code. `id` is random per sign-in and safe to show the browser: the MFA
 * screens key their client state on it, because Next keeps visited screens mounted and a new sign-in must not
 * inherit the last one's QR secret or lock.
 */
export type MfaStep = { id: string; mfaToken: string; email: string; next: string };

const BASE = { httpOnly: true, sameSite: "strict" as const, secure: SECURE_COOKIES, path: "/" };

function secondsUntil(iso: string, fallback: number): number {
  const ms = Date.parse(iso) - Date.now();
  return Number.isFinite(ms) && ms > 0 ? Math.floor(ms / 1000) : fallback;
}

/** Access token for the backend, or null when signed out. Request-time: call inside a Suspense boundary. */
export async function getAccessToken(): Promise<string | null> {
  return (await cookies()).get(SESSION_COOKIE)?.value ?? null;
}

/** Server Functions only (cookies cannot be set while rendering). */
export async function startSession(session: StaffSession): Promise<void> {
  const store = await cookies();
  const maxAge = secondsUntil(session.accessTokenExpiresAt, 15 * 60);
  store.set(SESSION_COOKIE, session.accessToken, { ...BASE, maxAge });
  if (session.staff.mustChangePassword) store.set(PASSWORD_CHANGE_COOKIE, "1", { ...BASE, maxAge });
  else store.delete(PASSWORD_CHANGE_COOKIE);
  store.delete(MFA_COOKIE);
}

/** After the password change, or when the API no longer asks for one. Server Functions only. */
export async function clearPasswordChange(): Promise<void> {
  (await cookies()).delete(PASSWORD_CHANGE_COOKIE);
}

export async function endSession(): Promise<void> {
  const store = await cookies();
  store.delete(SESSION_COOKIE);
  store.delete(MFA_COOKIE);
  store.delete(PASSWORD_CHANGE_COOKIE);
}

export async function setMfaStep(step: MfaStep, expiresAt: string): Promise<void> {
  const value = Buffer.from(JSON.stringify(step), "utf8").toString("base64url");
  (await cookies()).set(MFA_COOKIE, value, { ...BASE, maxAge: secondsUntil(expiresAt, 5 * 60) });
}

export async function getMfaStep(): Promise<MfaStep | null> {
  const raw = (await cookies()).get(MFA_COOKIE)?.value;
  if (!raw) return null;
  try {
    const step = JSON.parse(Buffer.from(raw, "base64url").toString("utf8")) as Partial<MfaStep>;
    if (typeof step.mfaToken !== "string" || !step.mfaToken) return null;
    return { id: String(step.id ?? ""), mfaToken: step.mfaToken, email: String(step.email ?? ""), next: String(step.next ?? "/") };
  } catch {
    return null;
  }
}

export async function clearMfaStep(): Promise<void> {
  (await cookies()).delete(MFA_COOKIE);
}
