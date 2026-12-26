import type { Metadata } from "next";

import { Breaches } from "@/components/settings/breaches";
import { DataRequests } from "@/components/settings/data-requests";
import { SettingsPage } from "@/components/settings/shell";
import { getNow, listDataBreaches, listDataRequests } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Data protection" };

/** A14b · Settings, data protection (Figma 113:693). The register of breaches is for PLATFORM_ADMIN only. */
export default function DataProtectionPage({ searchParams }: PageProps<"/settings/data-protection">) {
  return (
    <SettingsPage title={t.dataProtection.title} subtitle={t.dataProtection.subtitle} needs="dataRequests.handle">
      {async (roles) => {
        const open = (await searchParams).show !== "answered";
        const register = can(roles, "breaches.manage");
        const [now, requests, breaches] = await Promise.all([getNow(), attempt(() => listDataRequests(open)), register ? attempt(() => listDataBreaches()) : null]);
        return (
          <div className="flex flex-col gap-7">
            <DataRequests open={open} first={requests.data} error={requests.error?.friendly ?? null} now={now} />
            {breaches ? <Breaches first={breaches.data} error={breaches.error?.friendly ?? null} now={now} /> : null}
          </div>
        );
      }}
    </SettingsPage>
  );
}
