"use client";

import { useId, useRef, useState } from "react";

import { t } from "@/lib/strings";

type Props = {
  name?: string;
  invalid?: boolean;
  disabled?: boolean;
  autoFocus?: boolean;
  describedBy?: string;
  /** Clears the digits whenever it changes (pass the latest action state so a rejected code is wiped). */
  resetKey?: unknown;
};

/**
 * Six-box TOTP input (Figma "Auth/Code cell"). One real input sits over the boxes, so paste, autofill
 * (`one-time-code`) and screen readers behave like a normal text field.
 */
export function CodeInput({ name = "code", invalid, disabled, autoFocus, describedBy, resetKey }: Props) {
  const id = useId();
  const ref = useRef<HTMLInputElement>(null);
  const [value, setValue] = useState("");
  const [focused, setFocused] = useState(false);
  const [lastReset, setLastReset] = useState(resetKey);
  if (lastReset !== resetKey) {
    setLastReset(resetKey);
    setValue("");
  }

  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="sr-only">
        {t.auth.code.label}
      </label>
      <div className="relative">
        <div className="flex justify-between gap-2" aria-hidden>
          {Array.from({ length: 6 }, (_, i) => {
            const active = focused && !disabled && i === Math.min(value.length, 5);
            const border = invalid ? "border-danger" : active ? "border-2 border-teal" : "border-line";
            return (
              <span
                key={i}
                className={`flex h-15 flex-1 items-center justify-center rounded-control border bg-white text-2xl font-semibold text-ink ${border} ${disabled ? "opacity-45" : ""}`}
              >
                {value[i] ?? ""}
              </span>
            );
          })}
        </div>
        <input
          ref={ref}
          id={id}
          name={name}
          value={value}
          onChange={(e) => setValue(e.target.value.replace(/\D/g, "").slice(0, 6))}
          onFocus={() => setFocused(true)}
          onBlur={() => setFocused(false)}
          inputMode="numeric"
          autoComplete="one-time-code"
          pattern="\d{6}"
          maxLength={6}
          required
          disabled={disabled}
          autoFocus={autoFocus}
          aria-invalid={invalid || undefined}
          aria-describedby={describedBy}
          className="absolute inset-0 h-full w-full cursor-text opacity-0 disabled:cursor-not-allowed"
        />
      </div>
    </div>
  );
}
