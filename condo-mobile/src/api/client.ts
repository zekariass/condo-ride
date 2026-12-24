/**
 * Typed API client generated from api/openapi.json (`npm run api:types`).
 * Base URL: EXPO_PUBLIC_API_URL, or in development the machine running Metro on port 8095.
 */
import Constants from 'expo-constants';
import createClient, { type Middleware } from 'openapi-fetch';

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
}

export class ApiError extends Error {
  constructor(
    readonly problem: Problem,
  ) {
    super(problem.code);
    this.name = 'ApiError';
  }

  get code(): string {
    return this.problem.code;
  }
}

export function isProblem(value: unknown): value is Problem {
  return typeof value === 'object' && value !== null && typeof (value as Problem).code === 'string';
}

let currentLanguage: Language = 'am';
let accessTokenProvider: () => string | null = () => null;

/** Called by the i18n provider so every request carries Accept-Language. */
export function setApiLanguage(language: Language): void {
  currentLanguage = language;
}

/** Called by the session once authentication exists (M1). */
export function setAccessTokenProvider(provider: () => string | null): void {
  accessTokenProvider = provider;
}

const headers: Middleware = {
  onRequest({ request }) {
    request.headers.set('Accept-Language', currentLanguage);
    const token = accessTokenProvider();
    if (token) request.headers.set('Authorization', `Bearer ${token}`);
    return request;
  },
};

export const api = createClient<paths>({ baseUrl: resolveBaseUrl() });
api.use(headers);

/** Unwraps an openapi-fetch result: returns data or throws ApiError. */
export async function unwrap<T>(
  result: Promise<{ data?: T; error?: unknown; response: Response }>,
): Promise<T> {
  const { data, error, response } = await result;
  if (error !== undefined || !response.ok) {
    throw new ApiError(
      isProblem(error) ? error : { status: response.status, code: response.status >= 500 ? 'INTERNAL_ERROR' : 'MALFORMED_REQUEST' },
    );
  }
  return data as T;
}
