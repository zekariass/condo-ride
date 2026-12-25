import type { Metadata } from "next";
import { Suspense } from "react";

import { AuthHeading, FormSkeleton } from "@/components/auth/parts";
import { PasswordForm } from "@/components/auth/password-form";
import { getMe } from "@/lib/admin-api";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Change password" };

/**
 * A00d · Change password (Figma 64:620). Forced while the account has a temporary password (the proxy and the
 * console layout send every page here), and reachable from the sidebar otherwise.
 */
export default function PasswordPage() {
  return (
    <Suspense fallback={<FormSkeleton rows={3} />}>
      <Content />
    </Suspense>
  );
}

async function Content() {
  const me = await getMe();
  const forced = me.mustChangePassword;
  return (
    <>
      <AuthHeading title={t.password.title} subtitle={forced ? t.password.forcedSubtitle : t.password.subtitle} />
      <PasswordForm forced={forced} email={me.email} />
    </>
  );
}
