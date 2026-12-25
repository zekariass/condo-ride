import { NextResponse, type NextRequest } from "next/server";

import { MFA_COOKIE, PASSWORD_CHANGE_COOKIE, PASSWORD_PATH, SESSION_COOKIE } from "@/lib/auth-cookies";

/**
 * Optimistic auth gate (Next 16 proxy, formerly middleware). It only checks that the cookies exist; the backend
 * verifies the token on every call and a 401 sends the browser back to /login?reason=expired.
 *
 * - No session cookie → /login?next=<path>.
 * - /login/mfa and /login/enrol need the short-lived MFA step cookie, else → /login.
 * - While the signed-in account has a temporary password (cookie set at sign-in) → /password. The console layout
 *   checks `mustChangePassword` from the API as well, so a missing cookie does not skip the change.
 *
 * It never changes cookies: link prefetches pass through here too. A stale cookie is harmless, because the next
 * sign-in overwrites both and the backend rejects a dead token.
 *
 * Every response gets the Content-Security-Policy, built at request time so the storage origin is configurable.
 */
export function proxy(request: NextRequest) {
  return withSecurityHeaders(gate(request));
}

function gate(request: NextRequest): NextResponse {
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

  if (request.method === "GET" && pathname !== PASSWORD_PATH && request.cookies.has(PASSWORD_CHANGE_COOKIE)) {
    return NextResponse.redirect(new URL(PASSWORD_PATH, request.url));
  }
  return NextResponse.next();
}

const isDev = process.env.NODE_ENV !== "production";

function origin(url: string | undefined): string | null {
  if (!url) return null;
  try {
    return new URL(url).origin;
  } catch {
    return null;
  }
}

/**
 * Documents are shown straight from object storage through short-lived signed links (A02e), so the storage origin
 * is allowed for images and frames (PDFs), and for connections: receipts of payments go straight from the browser to
 * storage through a signed upload (A08). `STORAGE_PUBLIC_ORIGIN` takes one or more origins separated by spaces or
 * commas; locally the API signs links for `http://127.0.0.1:58333` (its storage.public-endpoint), so both spellings
 * of the local SeaweedFS are allowed by default. Map tiles come from OSM or the configured style. No nonces: the
 * console uses partial prerendering, which cannot carry one, so inline scripts are allowed (Next.js CSP guide,
 * "Without nonces").
 */
function contentSecurityPolicy(): string {
  const storage = (process.env.STORAGE_PUBLIC_ORIGIN ?? "http://localhost:58333 http://127.0.0.1:58333")
    .split(/[\s,]+/)
    .map((o) => origin(o))
    .filter(Boolean)
    .join(" ");
  const mapStyle = origin(process.env.NEXT_PUBLIC_MAP_STYLE_URL);
  const tiles = ["https://tile.openstreetmap.org", mapStyle].filter(Boolean).join(" ");
  const files = ["'self'", storage].filter(Boolean).join(" ");
  return [
    "default-src 'self'",
    `script-src 'self' 'unsafe-inline'${isDev ? " 'unsafe-eval'" : ""}`,
    "style-src 'self' 'unsafe-inline'",
    `img-src 'self' data: blob: ${tiles} ${storage}`.trim(),
    `connect-src 'self' ${tiles} ${storage}${isDev ? " ws: wss:" : ""}`,
    "worker-src 'self' blob:",
    "font-src 'self' data:",
    `frame-src ${files}`,
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join("; ");
}

function withSecurityHeaders(res: NextResponse): NextResponse {
  res.headers.set("Content-Security-Policy", contentSecurityPolicy());
  // Console addresses (driver ids and the like) stay out of requests to storage and map tiles.
  res.headers.set("Referrer-Policy", "same-origin");
  res.headers.set("X-Content-Type-Options", "nosniff");
  return res;
}

export const config = {
  // Everything except Next internals and static files (the map worker lives in /vendor).
  matcher: ["/((?!_next/static|_next/image|vendor/|favicon\\.ico|.*\\.(?:png|jpg|svg|ico|webp|txt|mjs|js|css|map)$).*)"],
};
