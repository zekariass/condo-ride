"use client";

import { AlertCircle, Clock } from "lucide-react";
import { useActionState, useState } from "react";

import { Banner, cls } from "@/components/ui";
import { signIn, type AuthFormState } from "@/lib/actions/auth";
import { formatWait, t } from "@/lib/strings";

import { useCountdown } from "./use-countdown";

/** A00a form (Figma 43:12; error states 43:399 wrong credentials, 43:434 rate limited). */
export function LoginForm({ next, notice }: { next: string; notice: string | null }) {
  const [state, action, pending] = useActionState<AuthFormState, FormData>(signIn, null);
  // Controlled, because React resets uncontrolled fields after a form action and the email should survive a retry.
  const [email, setEmail] = useState("");
  const error = state && !state.ok ? state : null;
  const wait = useCountdown(error?.code === "RATE_LIMITED" ? error.retryAfterSeconds : undefined, state);
  const locked = wait > 0;
  const wrong = error?.code === "INVALID_CREDENTIALS";

  return (
    <form action={action} className="flex flex-col gap-5" noValidate>
      <input type="hidden" name="next" value={next} />
      {notice && !error ? <Banner tone="info">{notice}</Banner> : null}
      {error ? (
        <Banner tone={error.code === "RATE_LIMITED" ? "warning" : "danger"}>
          {error.code === "RATE_LIMITED" ? <Clock size={18} className="mt-px shrink-0" aria-hidden /> : <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />}
          <span>{locked ? t.auth.rateLimited(formatWait(wait)) : error.message}</span>
        </Banner>
      ) : null}
      <div className="flex flex-col gap-1.5">
        <label htmlFor="email" className={cls.label}>
          {t.auth.signIn.email}
        </label>
        <input
          id="email"
          name="email"
          type="email"
          autoComplete="username"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          required
          autoFocus
          placeholder={t.auth.signIn.emailPlaceholder}
          className={`${cls.input} h-11`}
        />
      </div>
      <div className="flex flex-col gap-1.5">
        <label htmlFor="password" className={cls.label}>
          {t.auth.signIn.password}
        </label>
        <input
          id="password"
          name="password"
          type="password"
          autoComplete="current-password"
          required
          placeholder={t.auth.signIn.passwordPlaceholder}
          aria-invalid={wrong || undefined}
          className={`${cls.input} h-11`}
        />
      </div>
      <button type="submit" disabled={pending || locked} className={`${cls.btnPrimary} h-11 text-sm`}>
        {locked ? t.auth.signIn.tryAgainIn(formatWait(wait)) : pending ? t.auth.signIn.submitting : t.auth.signIn.submit}
      </button>
      <p className="text-center text-xs text-muted">{t.auth.signIn.help}</p>
    </form>
  );
}
