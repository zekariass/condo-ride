/**
 * Typed API client generated from api/openapi.json (`npm run api:types`).
 * Base URL: EXPO_PUBLIC_API_URL, or in development the machine running Metro on port 8095.
 *
 * Every request carries Accept-Language. Once the session registers an AuthHandler, requests outside /v1/auth/
 * also carry the access token; a 401 triggers one refresh and one retry (technical design §20.1).
 */
import Constants from 'expo-constants';
import createClient from 'openapi-fetch';

import type { Language } from '@/lib/format';

import type { paths } from './schema';

const DEV_BACKEND_PORT = 8095;

export function resolveBaseUrl(): string {
  const configured = process.env.EXPO_PUBLIC_API_URL;
  if (configured) return configured.replace(/\/+$/, '');
  // Metro's host is the developer machine, reachable from simulators and phones on the same network.
  const host = Constants.expoConfig?.hostUri?.split(':')[0] ?? 'localhost';
  return `http://${host}:${DEV_BACKEND_PORT}`;
}

/** RFC 9457 problem returned by the backend (API specification §1.5). Branch on `code`, never on text. */
export interface Problem {
  type?: string;
  title?: string;
  status: number;
  code: string;
  detail?: string;
  correlationId?: string;
  errors?: { field: string; message: string }[];
  /** OTP_INVALID. */
  attemptsRemaining?: number;
  /** RATE_LIMITED. */
  retryAfterSeconds?: number;
  /** BOOKINGS_UNRESOLVED. */
  bookingIds?: string[];
  /** ALREADY_REPEATED. */
  recurringBookingId?: string;
  /** ACCOUNT_IN_USE. */
  open?: string[];
}

export class ApiError extends Error {
  constructor(readonly problem: Problem) {
    super(problem.code);
    this.name = 'ApiError';
  }

  get code(): string {
    return this.problem.code;
  }
}

/** The request never reached the server (offline, DNS, timeout). */
export const NETWORK_ERROR = 'NETWORK_ERROR';

export function isProblem(value: unknown): value is Problem {
  return typeof value === 'object' && value !== null && typeof (value as Problem).code === 'string';
}

/** Provided by the session; keeps this module free of session imports. */
export interface AuthHandler {
  /** A usable access token, refreshing first when it is about to expire; null when signed out. */
  accessToken(): Promise<string | null>;
  /** The server rejected `rejected`: refresh once (shared by concurrent callers) and return the new token. */
  refreshAfterRejection(rejected: string): Promise<string | null>;
}

let currentLanguage: Language = 'am';
let auth: AuthHandler | null = null;

/** Called by the i18n provider so every request carries Accept-Language. */
export function setApiLanguage(language: Language): void {
  currentLanguage = language;
}

export function setAuthHandler(handler: AuthHandler | null): void {
  auth = handler;
}

/** For what does not go through `api`, such as pictures. Null when signed out or without a network. */
export async function accessToken(): Promise<string | null> {
  try {
    return (await auth?.accessToken()) ?? null;
  } catch {
    return null;
  }
}

/** Sign-in endpoints authenticate by their body, never by a bearer token. */
const AUTH_ENDPOINTS = '/v1/auth/';

type Interceptor = (request: Request) => Promise<Response | null>;
let devInterceptor: Interceptor | null = null;

/** Development builds only: lets a fixture answer requests (src/dev). Does nothing in production builds. */
export function setDevInterceptor(interceptor: Interceptor | null): void {
  if (__DEV__) devInterceptor = interceptor;
}

async function send(request: Request): Promise<Response> {
  if (__DEV__ && devInterceptor) {
    const answer = await devInterceptor(request);
    if (answer) return answer;
  }
  request.headers.set('Accept-Language', currentLanguage);
  if (!auth || request.url.includes(AUTH_ENDPOINTS)) return fetch(request);

  const token = await auth.accessToken();
  if (!token) return fetch(request);

  const retry = request.clone();
  request.headers.set('Authorization', `Bearer ${token}`);
  const response = await fetch(request);
  if (response.status !== 401) return response;

  const fresh = await auth.refreshAfterRejection(token);
  if (!fresh) return response;
  retry.headers.set('Authorization', `Bearer ${fresh}`);
  return fetch(retry);
}

export const api = createClient<paths>({ baseUrl: resolveBaseUrl(), fetch: send });

/**
 * Server clock minus device clock, from a response's Date header, so expiries and countdowns ignore a wrong
 * phone clock. 0 (trust the phone) when the header is missing or unparseable. Read it as soon as the response
 * arrives.
 */
export function clockOffset(response: Response): number {
  const serverNow = Date.parse(response.headers.get('Date') ?? '');
  return Number.isNaN(serverNow) ? 0 : serverNow - Date.now();
}

/** Unwraps an openapi-fetch result: returns data or throws ApiError (code NETWORK_ERROR when offline). */
export async function unwrap<T>(
  result: Promise<{ data?: T; error?: unknown; response: Response }>,
): Promise<T> {
  let outcome: { data?: T; error?: unknown; response: Response };
  try {
    outcome = await result;
  } catch {
    throw new ApiError({ status: 0, code: NETWORK_ERROR });
  }
  const { data, error, response } = outcome;
  if (error !== undefined || !response.ok) {
    throw new ApiError(
      isProblem(error)
        ? error
        : { status: response.status, code: response.status >= 500 ? 'INTERNAL_ERROR' : 'MALFORMED_REQUEST' },
    );
  }
  return data as T;
}
