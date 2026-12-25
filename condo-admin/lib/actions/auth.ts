"use server";

import { randomUUID } from "node:crypto";

import { redirect } from "next/navigation";
import QRCode from "qrcode";

import { staffAuth } from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import { PASSWORD_PATH, safeNext } from "@/lib/auth-cookies";
import { BRAND } from "@/lib/brand-colors";
import { clearMfaStep, endSession, getMfaStep, setMfaStep, startSession } from "@/lib/session";
import { t } from "@/lib/strings";

export type AuthFormState = { ok: true } | ActionError | null;

const CODE = /^\d{6}$/;

/** Unknown, used, expired or exhausted mfaToken (API: 401 UNAUTHENTICATED): start again from the password. */
const DEAD_MFA_TOKEN = new Set(["UNAUTHENTICATED", "TOKEN_EXPIRED"]);

/** Step 1: email + password → short-lived MFA step cookie → enrol or verify. */
export async function signIn(_prev: AuthFormState, form: FormData): Promise<AuthFormState> {
  const email = String(form.get("email") ?? "").trim();
  const password = String(form.get("password") ?? "");
  const next = safeNext(String(form.get("next") ?? ""));
  if (!email || !password) return { ok: false, code: "REQUIRED", message: t.auth.signIn.required };

  let enrolled: boolean;
  try {
    const res = await staffAuth.login(email, password);
    await setMfaStep({ id: randomUUID(), mfaToken: res.mfaToken, email, next }, res.mfaTokenExpiresAt);
    enrolled = res.mfaEnrolled;
  } catch (err) {
    return toActionError(err);
  }
  redirect(enrolled ? "/login/mfa" : "/login/enrol");
}

async function finishWithCode(form: FormData, call: (mfaToken: string, code: string) => ReturnType<typeof staffAuth.verify>) {
  const step = await getMfaStep();
  if (!step) redirect("/login?reason=mfa-expired");
  const code = String(form.get("code") ?? "").replace(/\D/g, "");
  if (!CODE.test(code)) return { ok: false, code: "REQUIRED", message: t.auth.code.incomplete } satisfies ActionError;

  let mustChangePassword = false;
  try {
    const session = await call(step.mfaToken, code);
    await startSession(session);
    mustChangePassword = session.staff.mustChangePassword;
  } catch (err) {
    const e = toActionError(err);
    if (DEAD_MFA_TOKEN.has(e.code)) {
      await clearMfaStep();
      redirect("/login?reason=mfa-expired");
    }
    // Verify on an account without MFA (MFA_REQUIRED) → set it up; confirm on an account that already has it
    // (INVALID_STATE) → verify. The mfaToken stays valid in both cases.
    if (e.code === "MFA_REQUIRED") redirect("/login/enrol");
    if (e.code === "INVALID_STATE") redirect("/login/mfa");
    // On a lock (MFA_INVALID with attemptsRemaining 0, or RATE_LIMITED) the cookie stays: changing it here would
    // re-render the page and bounce to /login before the lock message shows. The token is dead on the backend, and
    // the next sign-in replaces the cookie.
    return e;
  }
  // A temporary password is changed first (A00d); the proxy would bounce there anyway, but without the right URL.
  redirect(mustChangePassword ? PASSWORD_PATH : safeNext(step.next));
}

export type EnrolmentSecret = { secret: string; qrSrc: string };

/**
 * Step 2a, first part: ask the backend for the TOTP secret of this MFA step and draw its QR code. Called once
 * by the enrol screen after mount (not during render, so page re-renders never repeat the POST).
 */
export async function startEnrolment(): Promise<{ ok: true; data: EnrolmentSecret } | ActionError> {
  const step = await getMfaStep();
  if (!step) redirect("/login?reason=mfa-expired");
  let res: Awaited<ReturnType<typeof staffAuth.enrol>>;
  try {
    res = await staffAuth.enrol(step.mfaToken);
  } catch (err) {
    const e = toActionError(err);
    if (DEAD_MFA_TOKEN.has(e.code)) {
      await clearMfaStep();
      redirect("/login?reason=mfa-expired");
    }
    // Already enrolled (409 INVALID_STATE): this account signs in with a code instead.
    if (e.code === "INVALID_STATE") redirect("/login/mfa");
    return e;
  }
  const svg = await QRCode.toString(res.otpauthUri, {
    type: "svg",
    margin: 0,
    errorCorrectionLevel: "M",
    color: { dark: BRAND.ink, light: BRAND.white },
  });
  return { ok: true, data: { secret: res.secret, qrSrc: `data:image/svg+xml;utf8,${encodeURIComponent(svg)}` } };
}

/** Step 2a (first sign-in): confirm the authenticator with its first code. */
export async function confirmEnrolment(_prev: AuthFormState, form: FormData): Promise<AuthFormState> {
  return finishWithCode(form, staffAuth.confirmEnrol);
}

/** Step 2b: TOTP code. */
export async function verifyCode(_prev: AuthFormState, form: FormData): Promise<AuthFormState> {
  return finishWithCode(form, staffAuth.verify);
}

export async function signOut(): Promise<void> {
  try {
    await staffAuth.logout();
  } catch {
    // Signing out locally matters more than telling the backend; an expired token is already signed out.
  }
  await endSession();
  redirect("/login?reason=signed-out");
}
