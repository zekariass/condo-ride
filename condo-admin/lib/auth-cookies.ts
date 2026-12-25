/**
 * Cookie names shared by proxy.ts and the server code. No server-only imports here: proxy.ts loads this file.
 *
 * The browser never sees the staff JWT: Next server code holds it in an httpOnly cookie and adds the
 * Authorization header itself (backend-for-frontend).
 */
export const SESSION_COOKIE = "cr_admin_session";
/** Short-lived sign-in step between password and TOTP: `{mfaToken, email, next}`. */
export const MFA_COOKIE = "cr_admin_mfa";

/** Where `/login?reason=…` comes from. The proxy clears the session cookie for `expired`. */
export type LoginReason = "expired" | "mfa-expired" | "signed-out";

/** Only same-origin absolute paths are accepted as a post-sign-in destination. */
export function safeNext(next: string | null | undefined): string {
  if (!next || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/\\")) return "/";
  if (next.startsWith("/login")) return "/";
  return next;
}
