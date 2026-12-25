import { NextResponse, type NextRequest } from "next/server";

import { MFA_COOKIE, SESSION_COOKIE } from "@/lib/auth-cookies";

/**
 * Optimistic auth gate (Next 16 proxy, formerly middleware). It only checks that the cookies exist; the backend
 * verifies the token on every call and a 401 sends the browser back to /login?reason=expired.
 *
 * - No session cookie → /login?next=<path>.
 * - /login/mfa and /login/enrol need the short-lived MFA step cookie, else → /login.
 *
 * It never changes cookies: link prefetches pass through here too. A stale cookie is harmless, because the next
 * sign-in overwrites both and the backend rejects a dead token.
 */
export function proxy(request: NextRequest) {
  const { pathname, search } = request.nextUrl;

  if (pathname === "/login") return NextResponse.next();

  if (pathname.startsWith("/login/")) {
    if (request.method === "GET" && !request.cookies.has(MFA_COOKIE)) {
      return NextResponse.redirect(new URL("/login?reason=mfa-expired", request.url));
    }
    return NextResponse.next();
  }

  if (!request.cookies.has(SESSION_COOKIE)) {
    const login = new URL("/login", request.url);
    if (pathname !== "/") login.searchParams.set("next", pathname + search);
    return NextResponse.redirect(login);
  }
  return NextResponse.next();
}

export const config = {
  // Everything except Next internals and static files (the map worker lives in /vendor).
  matcher: ["/((?!_next/static|_next/image|vendor/|favicon\\.ico|.*\\.(?:png|jpg|svg|ico|webp|txt|mjs|js|css|map)$).*)"],
};
