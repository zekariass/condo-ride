import type { Metadata } from "next";
import { Suspense } from "react";

import { LoginForm } from "@/components/auth/login-form";
import { AuthHeading, FormSkeleton, MockHint } from "@/components/auth/parts";
import { safeNext } from "@/lib/auth-cookies";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Sign in" };

const NOTICE: Record<string, string> = {
  expired: t.auth.signIn.expired,
  "mfa-expired": t.auth.signIn.mfaExpired,
  "signed-out": t.auth.signIn.signedOut,
};

/** A00a · Staff sign-in. */
export default function LoginPage({ searchParams }: PageProps<"/login">) {
  return (
    <>
      <AuthHeading title={t.auth.signIn.title} subtitle={t.auth.signIn.subtitle} />
      <MockHint />
      <Suspense fallback={<FormSkeleton rows={2} />}>
        <Form searchParams={searchParams} />
      </Suspense>
    </>
  );
}

async function Form({ searchParams }: { searchParams: PageProps<"/login">["searchParams"] }) {
  const params = await searchParams;
  const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);
  const reason = one(params.reason);
  return <LoginForm next={safeNext(one(params.next))} notice={reason ? (NOTICE[reason] ?? null) : null} />;
}
