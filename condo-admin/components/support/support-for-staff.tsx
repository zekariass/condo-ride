import { getMe, getSupportSummary } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";

import { SupportBadge } from "./badge";

/** Beside "Support" in the sidebar, for those who may answer. The first number comes with the page. */
export async function SupportForStaff() {
  const me = await attempt(getMe);
  if (!me.data || !can(me.data.roles, "support.handle")) return null;
  const summary = await attempt(getSupportSummary);
  return <SupportBadge initial={summary.data} />;
}
