"use client";

import { AlertCircle } from "lucide-react";
import { useActionState } from "react";

import { describedBy } from "@/components/routes/field";
import { Banner, cls } from "@/components/ui";
import { signOut } from "@/lib/actions/auth";
import { changePasswordAction, continueToConsole, type PasswordFormState } from "@/lib/actions/staff";
import { t } from "@/lib/strings";

/** A00d form. A wrong current password comes back as VALIDATION_FAILED on `currentPassword`. */
export function PasswordForm({ forced, email }: { forced: boolean; email: string }) {
  const p = t.password;
  const [state, action, pending] = useActionState<PasswordFormState, FormData>(changePasswordAction, null);
  const fe = state?.fieldErrors ?? {};
  const other = state && !Object.keys(fe).length ? (state.detail ?? state.message) : null;

  const field = (name: "currentPassword" | "newPassword" | "confirmPassword", label: string, autoComplete: string, hint?: string) => (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={name} className={cls.label}>
        {label}
      </label>
      <input
        id={name}
        name={name}
        type="password"
        autoComplete={autoComplete}
        required
        aria-invalid={!!fe[name] || undefined}
        aria-describedby={describedBy(name, fe[name], hint)}
        className={`${cls.input} h-11`}
        autoFocus={name === "currentPassword"}
      />
      {fe[name] ? (
        <p id={`${name}-error`} className="text-xs font-medium text-danger">
          {fe[name]}
        </p>
      ) : hint ? (
        <p id={`${name}-hint`} className="text-xs text-muted">
          {hint}
        </p>
      ) : null}
    </div>
  );

  return (
    <div className="flex flex-col gap-5">
      <form action={action} className="flex flex-col gap-5" noValidate>
        {other ? (
          <Banner tone="danger">
            <AlertCircle size={18} className="mt-px shrink-0" aria-hidden />
            <span>{other}</span>
          </Banner>
        ) : null}
        {/* Lets password managers file the new password under the right account. */}
        <input type="email" name="username" autoComplete="username" value={email} readOnly hidden />
        {field("currentPassword", forced ? p.currentTemp : p.current, "current-password")}
        {field("newPassword", p.next, "new-password", p.nextHint)}
        {field("confirmPassword", p.confirm, "new-password")}
        <button type="submit" disabled={pending} className={`${cls.btnPrimary} h-11 text-sm`}>
          {pending ? p.submitting : p.submit}
        </button>
      </form>
      <div className="flex items-center justify-center gap-1 text-xs text-muted">
        <span>{p.signedInAs(email)}</span>
        <span aria-hidden>·</span>
        <form action={signOut}>
          <button type="submit" className="font-semibold text-teal hover:text-teal-dark">
            {p.signOut}
          </button>
        </form>
      </div>
      {!forced ? (
        <form action={continueToConsole} className="flex justify-center">
          <button type="submit" className="text-xs font-semibold text-teal hover:text-teal-dark">
            {p.back}
          </button>
        </form>
      ) : null}
    </div>
  );
}
