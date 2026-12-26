import type { Metadata } from "next";

import { Rules } from "@/components/settings/rules";
import { SettingsPage } from "@/components/settings/shell";
import { Card, ErrorState } from "@/components/ui";
import { listRules } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Rules" };

/** A14 · Settings, rules (Figma 113:77). */
export default function RulesPage() {
  return (
    <SettingsPage title={t.rules.title} subtitle={t.rules.subtitle} needs="rules.read">
      {async (roles) => {
        const rules = await attempt(listRules);
        if (rules.error)
          return (
            <Card>
              <ErrorState message={rules.error.friendly} />
            </Card>
          );
        return <Rules rules={rules.data} mayChange={can(roles, "rules.change")} />;
      }}
    </SettingsPage>
  );
}
