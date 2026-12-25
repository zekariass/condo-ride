import type { Metadata } from "next";
import { Suspense } from "react";

import { CodeForm } from "@/components/auth/code-form";
import { AuthHeading, FormSkeleton, MockHint } from "@/components/auth/parts";
import { getMfaStep } from "@/lib/session";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Two-step verification" };

/** A00c · MFA verify (Figma 43:366). */
export default function VerifyPage() {
  return (
    <Suspense fallback={<FormSkeleton rows={1} />}>
      <Verify />
    </Suspense>
  );
}

async function Verify() {
  const step = await getMfaStep();
  return (
    <>
      <AuthHeading title={t.auth.verify.title} subtitle={t.auth.verify.subtitle(step?.email || null)} />
      <MockHint />
      <CodeForm key={step?.id} mode="verify" />
    </>
  );
}
