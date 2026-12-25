"use client";

import { Lock } from "lucide-react";
import Link from "next/link";
import { useActionState } from "react";

import { Banner, cls } from "@/components/ui";
import { confirmEnrolment, verifyCode, type AuthFormState } from "@/lib/actions/auth";
import { formatWait, t } from "@/lib/strings";

import { CodeInput } from "./code-input";
import { useCountdown } from "./use-countdown";

type Props = { mode: "verify" | "enrol" };

/**
 * TOTP step of A00b (enrol, Figma 43:41 / 43:468) and A00c (verify, Figma 43:366 / 43:794 / 43:828).
 * MFA_INVALID shows attempts left; RATE_LIMITED (or no attempts left) locks the step and sends the user back.
 */
export function CodeForm({ mode }: Props) {
  const [state, action, pending] = useActionState<AuthFormState, FormData>(mode === "enrol" ? confirmEnrolment : verifyCode, null);
  const error = state && !state.ok ? state : null;
  const wait = useCountdown(error?.code === "RATE_LIMITED" ? error.retryAfterSeconds : undefined, state);
  const locked = error?.code === "RATE_LIMITED" || (error?.code === "MFA_INVALID" && error.attemptsRemaining === 0);
  const copy = mode === "enrol" ? t.auth.enrol : t.auth.verify;

  if (locked) {
    return (
      <div className="flex flex-col gap-5">
        <Banner tone="danger">
          <Lock size={18} className="mt-px shrink-0" aria-hidden />
          <span>
            {error.code === "RATE_LIMITED" && wait > 0 ? t.auth.code.locked(formatWait(wait)) : error.message}
          </span>
        </Banner>
        <CodeInput disabled />
        <Link href="/login" className={`${cls.btnPrimary} h-11 text-sm`}>
          {t.auth.verify.back}
        </Link>
      </div>
    );
  }

  return (
    <form action={action} className="flex flex-col gap-5">
      <CodeInput invalid={!!error} autoFocus={mode === "verify"} describedBy={error ? "code-error" : undefined} resetKey={state} />
      {error ? (
        <p id="code-error" role="alert" className="-mt-2 text-xs font-medium text-danger">
          {error.code === "MFA_INVALID" && mode === "enrol" ? t.auth.code.enrolMismatch(error.attemptsRemaining) : error.message}
        </p>
      ) : null}
      <button type="submit" disabled={pending} className={`${cls.btnPrimary} h-11 text-sm`}>
        {pending ? copy.submitting : copy.submit}
      </button>
      {mode === "verify" ? <p className="-mt-2 text-center text-xs text-muted">{t.auth.verify.help}</p> : null}
      <Link href="/login" className="text-center text-[13px] font-semibold text-teal hover:text-teal-dark">
        {mode === "verify" ? t.auth.verify.otherAccount : t.auth.enrol.back}
      </Link>
    </form>
  );
}
