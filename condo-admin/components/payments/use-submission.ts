"use client";

import { unstable_rethrow } from "next/navigation";
import { useCallback, useRef, useState, useTransition } from "react";

import type { ActionError } from "@/lib/api";
import { t } from "@/lib/strings";

type Result = { ok: true } | ActionError;

/** After these the request may have been carried out, so the next attempt must carry the same key. */
const UNKNOWN_OUTCOME = ["NETWORK_ERROR", "INTERNAL_ERROR", "SERVICE_UNAVAILABLE", "REQUEST_IN_PROGRESS"];

/**
 * Sends one request at most once. Every attempt has an idempotency key; repeating the same input after an attempt whose
 * outcome is unknown uses the same key, so the API answers with what it did the first time. A definite answer, or other
 * input, starts a new key: the API would repeat an old refusal otherwise.
 */
export function useAttempt() {
  const last = useRef<{ input: string; key: string } | null>(null);
  return useCallback(async (input: unknown, send: (key: string) => Promise<Result>): Promise<Result> => {
    const fingerprint = JSON.stringify(input);
    const key = last.current?.input === fingerprint ? last.current.key : crypto.randomUUID();
    last.current = { input: fingerprint, key };
    let res: Result;
    try {
      res = await send(key);
    } catch (err) {
      // A redirect to the sign-in page also arrives as an error.
      unstable_rethrow(err);
      res = { ok: false, code: "NETWORK_ERROR", message: "" };
    }
    if (!res.ok && UNKNOWN_OUTCOME.includes(res.code)) return { ok: false, code: res.code, message: t.payments.form.unknownOutcome };
    last.current = null;
    return res;
  }, []);
}

/** {@link useAttempt} with the pending and error state of a form. */
export function useSubmission() {
  const attempt = useAttempt();
  const [error, setError] = useState<ActionError | null>(null);
  const [pending, start] = useTransition();

  function submit(input: unknown, send: (key: string) => Promise<Result>, onDone: () => void) {
    setError(null);
    start(async () => {
      const res = await attempt(input, send);
      if (res.ok) onDone();
      else setError(res);
    });
  }

  return { submit, pending, error, setError };
}

/** The message for a field; the API may name a member of it ("amount.amountMinor"). */
export function fieldError(error: ActionError | null, field: string): string | undefined {
  return Object.entries(error?.fieldErrors ?? {}).find(([name]) => name === field || name.startsWith(`${field}.`))?.[1];
}
