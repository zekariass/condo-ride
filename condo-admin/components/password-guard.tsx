import { redirect } from "next/navigation";

import { getMe } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { PASSWORD_PATH } from "@/lib/auth-cookies";

/**
 * Sends the console to /password while the account still has a temporary password. The proxy already does this
 * from the sign-in cookie; this covers a session without it. Renders nothing.
 */
export async function PasswordGuard() {
  const me = await attempt(getMe);
  if (me.data?.mustChangePassword) redirect(PASSWORD_PATH);
  return null;
}
