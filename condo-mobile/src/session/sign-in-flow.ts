/**
 * The code challenge between the phone and verify steps of P02. Kept in memory, not in route params, so the
 * phone number never appears in a URL or navigation state.
 */
import { api, ApiError, clockOffset, NETWORK_ERROR, unwrap } from '@/api/client';
import type { components } from '@/api/schema';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';

import { tokenStore } from './token-store';

export type CodeSent = components['schemas']['CodeSent'];

export interface Challenge extends CodeSent {
  /** E.164. */
  phone: string;
  /** Server clock minus device clock, from the response Date header, so countdowns ignore a wrong phone clock. */
  clockOffsetMs: number;
}

let current: Challenge | null = null;

export const signInFlow = {
  /** POST /v1/auth/otp for an E.164 number; the new challenge replaces any earlier one. */
  async requestCode(phone: string): Promise<Challenge> {
    const deviceId = await tokenStore.deviceId();
    const request = api.POST('/v1/auth/otp', { body: { phone, deviceId } });
    const sent = await unwrap(request);
    current = { ...sent, phone, clockOffsetMs: clockOffset((await request).response) };
    return current;
  },
  current(): Challenge | null {
    return current;
  },
  finish(): void {
    current = null;
  },
};

/** Seconds until a server timestamp, by the server's clock. */
export function secondsUntil(iso: string, challenge: Challenge): number {
  return Math.max(0, (Date.parse(iso) - (Date.now() + challenge.clockOffsetMs)) / 1000);
}

/** `95` → `1:35`. */
export function formatCountdown(seconds: number): string {
  const s = Math.max(0, Math.ceil(seconds));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}

/** What to tell the person for a failed sign-in request. Branches on the problem code only. */
export function signInErrorMessage(error: unknown, m: Messages): string {
  if (!(error instanceof ApiError)) return m.signIn.generic;
  const { problem } = error;
  switch (problem.code) {
    case NETWORK_ERROR:
      return m.signIn.offline;
    case 'VALIDATION_FAILED':
      return m.signIn.phoneInvalid;
    case 'RATE_LIMITED':
      return interpolate(m.signIn.rateLimited, { time: formatCountdown(problem.retryAfterSeconds ?? 60) });
    case 'SERVICE_UNAVAILABLE':
      return m.signIn.smsUnavailable;
    case 'OTP_INVALID':
      return problem.attemptsRemaining === 1
        ? m.signIn.wrongCodeOne
        : interpolate(m.signIn.wrongCode, { count: problem.attemptsRemaining ?? 0 });
    case 'OTP_EXPIRED':
      return m.signIn.codeExpired;
    case 'OTP_ATTEMPTS_EXCEEDED':
      return m.signIn.tooManyAttempts;
    case 'ACCOUNT_DISABLED':
      return m.signIn.accountDisabled;
    default:
      return m.signIn.generic;
  }
}
