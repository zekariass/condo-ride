import "server-only";

import { headers as requestHeaders } from "next/headers";
import { redirect } from "next/navigation";

import type { FieldError, Problem } from "./api-types";
import { API_URL, MOCK_API } from "./config";
import { getAccessToken } from "./session";
import { problemMessage } from "./strings";

/** A backend problem (RFC 9457), or NETWORK_ERROR when the API could not be reached. */
export class ApiError extends Error {
  constructor(readonly problem: Problem) {
    super(problem.code);
    this.name = "ApiError";
  }
  get code() {
    return this.problem.code;
  }
  get status() {
    return this.problem.status;
  }
  /** Friendly English message for the UI. */
  get friendly() {
    return problemMessage(this.problem);
  }
}

type Method = "GET" | "POST" | "PUT" | "PATCH" | "DELETE";

type RequestOptions = {
  body?: unknown;
  query?: Record<string, string | number | undefined | null>;
  /** Staff sign-in endpoints authenticate by their body, not a bearer token. */
  anonymous?: boolean;
  /** For (I) endpoints: the same key for the same attempt, so a repeat after a lost answer does nothing twice. */
  idempotencyKey?: string;
};

export type RawResponse = { status: number; body: unknown };

function isProblem(value: unknown): value is Problem {
  return typeof value === "object" && value !== null && typeof (value as Problem).code === "string";
}

function buildPath(path: string, query?: RequestOptions["query"]): string {
  if (!query) return path;
  const params = new URLSearchParams();
  for (const [k, v] of Object.entries(query)) if (v !== undefined && v !== null && v !== "") params.set(k, String(v));
  const qs = params.toString();
  return qs ? `${path}?${qs}` : path;
}

/**
 * The address of the member of staff, for the API's sign-in limits and its audit log; otherwise everybody would count
 * as this server. The API believes it only from the addresses in CONDO_TRUSTED_PROXIES.
 */
async function forwardedFor(): Promise<Record<string, string>> {
  const address = (await requestHeaders()).get("x-forwarded-for");
  return address ? { "X-Forwarded-For": address } : {};
}

async function send(method: Method, path: string, body: unknown, token: string | null, idempotencyKey?: string): Promise<RawResponse> {
  // NODE_ENV is repeated inline so production builds drop this branch and never bundle the mock.
  if (process.env.NODE_ENV !== "production" && MOCK_API) {
    const { handleMock } = await import("./mock/server");
    return handleMock(method, path, body, token, idempotencyKey);
  }
  const headers: Record<string, string> = { Accept: "application/json, application/problem+json", "Accept-Language": "en", ...(await forwardedFor()) };
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (token) headers.Authorization = `Bearer ${token}`;
  if (idempotencyKey) headers["Idempotency-Key"] = idempotencyKey;
  let res: Response;
  try {
    res = await fetch(`${API_URL}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      cache: "no-store",
      signal: AbortSignal.timeout(15_000),
    });
  } catch {
    return { status: 0, body: { status: 0, code: "NETWORK_ERROR" } satisfies Problem };
  }
  if (res.status === 204) return { status: 204, body: undefined };
  const text = await res.text();
  let parsed: unknown = undefined;
  if (text) {
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = undefined;
    }
  }
  if (!res.ok && !isProblem(parsed)) {
    const retryAfter = Number(res.headers.get("Retry-After"));
    parsed = {
      status: res.status,
      code: res.status === 401 ? "UNAUTHENTICATED" : res.status === 429 ? "RATE_LIMITED" : res.status >= 500 ? "INTERNAL_ERROR" : "HTTP_" + res.status,
      retryAfterSeconds: Number.isFinite(retryAfter) && retryAfter > 0 ? retryAfter : undefined,
    } satisfies Problem;
  }
  return { status: res.status, body: parsed };
}

/**
 * Calls the backend from server code. Adds the staff bearer token from the session cookie, throws ApiError for
 * problems, and on a 401 for an authenticated call sends the browser to /login (the proxy then clears the
 * stale cookie). Request-time: use inside a Suspense boundary, a Server Function or a Route Handler.
 */
export async function api<T>(method: Method, path: string, options: RequestOptions = {}): Promise<T> {
  const token = options.anonymous ? null : await getAccessToken();
  if (!options.anonymous && !token) redirect("/login?reason=expired");
  const { status, body } = await send(method, buildPath(path, options.query), options.body, token, options.idempotencyKey);
  if (status >= 200 && status < 300) return body as T;
  const problem: Problem = isProblem(body) ? { ...body, status: body.status || status } : { status, code: "HTTP_" + status };
  if (!options.anonymous && status === 401) redirect("/login?reason=expired");
  throw new ApiError(problem);
}

/** A file that the API sends: on its way, not read here. */
export type ApiFile = { body: BodyInit; headers: Record<string, string> };

/** Making a file with many lines takes longer than an ordinary call. */
const FILE_TIMEOUT_MS = 120_000;

/** {@link api} for an endpoint that answers with a file. Its size and name come from the API. */
export async function apiFile(path: string, body: unknown): Promise<ApiFile> {
  const token = await getAccessToken();
  if (!token) throw new ApiError({ status: 401, code: "UNAUTHENTICATED" });
  if (process.env.NODE_ENV !== "production" && MOCK_API) {
    const { handleMock } = await import("./mock/server");
    const res = await handleMock("POST", path, body, token);
    if (res.status >= 300) throw new ApiError(isProblem(res.body) ? res.body : { status: res.status, code: "HTTP_" + res.status });
    return res.body as ApiFile;
  }
  let res: Response;
  try {
    res = await fetch(`${API_URL}${path}`, {
      method: "POST",
      headers: { Accept: "text/csv, application/problem+json", "Accept-Language": "en", "Content-Type": "application/json", Authorization: `Bearer ${token}`, ...(await forwardedFor()) },
      body: JSON.stringify(body),
      cache: "no-store",
      signal: AbortSignal.timeout(FILE_TIMEOUT_MS),
    });
  } catch {
    throw new ApiError({ status: 0, code: "NETWORK_ERROR" });
  }
  if (!res.ok || !res.body) {
    const problem: unknown = await res.json().catch(() => null);
    throw new ApiError(isProblem(problem) ? problem : { status: res.status, code: res.status >= 500 ? "INTERNAL_ERROR" : "HTTP_" + res.status });
  }
  const headers: Record<string, string> = {};
  for (const name of ["Content-Type", "Content-Disposition", "Content-Length"]) {
    const value = res.headers.get(name);
    if (value) headers[name] = value;
  }
  return { body: res.body, headers };
}

/** Field errors keyed by field name (first message wins). */
export function fieldErrors(errors: FieldError[] | undefined): Record<string, string> {
  const out: Record<string, string> = {};
  for (const e of errors ?? []) if (!(e.field in out)) out[e.field] = e.message;
  return out;
}

/** What a Server Action returns to its form when the backend says no. */
export type ActionError = {
  ok: false;
  message: string;
  code: string;
  /** The API's own explanation, for problems whose `detail` is meant for staff (e.g. 409 INVALID_STATE on places). */
  detail?: string;
  fieldErrors?: Record<string, string>;
  attemptsRemaining?: number;
  retryAfterSeconds?: number;
};

export function toActionError(err: unknown): ActionError {
  if (err instanceof ApiError) {
    return {
      ok: false,
      message: err.friendly,
      code: err.code,
      detail: err.problem.detail,
      fieldErrors: err.problem.errors?.length ? fieldErrors(err.problem.errors) : undefined,
      attemptsRemaining: err.problem.attemptsRemaining,
      retryAfterSeconds: err.problem.retryAfterSeconds,
    };
  }
  throw err;
}

/** For Server Components: resolve to data or a friendly error instead of throwing into an error boundary. */
export async function attempt<T>(fn: () => Promise<T>): Promise<{ data: T; error: null } | { data: null; error: ApiError }> {
  try {
    return { data: await fn(), error: null };
  } catch (err) {
    if (err instanceof ApiError) return { data: null, error: err };
    throw err;
  }
}
