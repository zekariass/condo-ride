import type { Metadata } from "next";
import { Suspense } from "react";

import { EnrolPanel } from "@/components/auth/enrol-panel";
import { AuthHeading, FormSkeleton, MockHint } from "@/components/auth/parts";
import { getMfaStep } from "@/lib/session";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Set up two-step verification" };

/** A00b · MFA enrolment (Figma 43:41): QR + manual key + first code. proxy.ts requires the MFA step cookie. */
export default function EnrolPage() {
  return (
    <>
      <AuthHeading title={t.auth.enrol.title} subtitle={t.auth.enrol.subtitle} />
      <MockHint />
      <Suspense fallback={<FormSkeleton rows={1} />}>
        <Panel />
      </Suspense>
    </>
  );
}

/** Keyed by the sign-in step, so each sign-in asks the API for its own secret. */
async function Panel() {
  const step = await getMfaStep();
  return <EnrolPanel key={step?.id} />;
}
