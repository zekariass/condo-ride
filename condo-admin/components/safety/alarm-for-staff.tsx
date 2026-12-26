import { getIncidentSummary, getMe } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";

import { AlarmBar } from "./alarm";

/** Only for those who may look at a call for help. The first number comes with the page. */
export async function AlarmForStaff() {
  const me = await attempt(getMe);
  if (!me.data || !can(me.data.roles, "safety.handle")) return null;
  const summary = await attempt(getIncidentSummary);
  return <AlarmBar initial={summary.data} />;
}
