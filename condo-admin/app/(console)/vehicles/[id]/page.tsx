import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { NoAccess } from "@/components/role-gate";
import { Card, cls, ErrorState, Skeleton } from "@/components/ui";
import { VehicleDetail, type VehicleDocGroup, type VehicleDriverRow } from "@/components/verification/vehicle-detail";
import { getDriver, getMe, getVehicle } from "@/lib/admin-api";
import { attempt } from "@/lib/api";
import { can, verificationAbilities } from "@/lib/roles";
import { t } from "@/lib/strings";

export const metadata: Metadata = { title: "Vehicle" };

/** A05a · Vehicle detail (Figma 62:64). */
export default function VehiclePage({ params }: PageProps<"/vehicles/[id]">) {
  return (
    <Suspense fallback={<DetailSkeleton />}>
      <Detail params={params} />
    </Suspense>
  );
}

async function Detail({ params }: Pick<PageProps<"/vehicles/[id]">, "params">) {
  const [{ id }, me] = await Promise.all([params, getMe()]);
  if (!can(me.roles, "verification.read")) return <NoAccess title={t.verification.noAccessTitle} body={t.verification.noAccessBody} />;
  const vehicle = await attempt(() => getVehicle(id));
  if (vehicle.error) {
    return (
      <Card>
        <ErrorState
          message={vehicle.error.code === "NOT_FOUND" ? t.vehicles.notFound : vehicle.error.friendly}
          action={
            <Link href="/vehicles" className={cls.btnSecondary}>
              {t.vehicles.back}
            </Link>
          }
        />
      </Card>
    );
  }
  const v = vehicle.data;
  // AdminVehicle names no drivers and carries no documents: both come from the linked drivers' review records.
  const details = await Promise.all(v.drivers.map((r) => attempt(() => getDriver(r.driverId))));
  const drivers: VehicleDriverRow[] = v.drivers.map((r, i) => ({ ...r, name: details[i].data?.name, driverStatus: details[i].data?.status }));
  const groups: VehicleDocGroup[] = [];
  v.drivers.forEach((r, i) => {
    const d = details[i].data;
    if (!d || r.status !== "ACTIVE") return;
    // The registering driver uploads the vehicle's documents; a linked driver only their owner's authorisation.
    const items = d.documents.filter((x) => x.vehicleId === v.id && (r.relation === "OWNER" ? x.type !== "OWNER_AUTHORISATION" : x.type === "OWNER_AUTHORISATION"));
    if (items.length) groups.push({ driverId: d.id, driverName: d.name, driverStatus: d.status, items });
  });
  return <VehicleDetail key={v.id} vehicle={v} drivers={drivers} groups={groups} can={verificationAbilities(me.roles)} />;
}

function DetailSkeleton() {
  return (
    <div className="flex flex-col gap-5" aria-busy="true">
      <span className="sr-only">{t.common.loading}</span>
      <Skeleton className="h-14 w-1/3" />
      <div className="flex flex-col gap-4 xl:flex-row">
        <div className="flex flex-1 flex-col gap-4">
          <Skeleton className="h-48 rounded-card" />
          <Skeleton className="h-64 rounded-card" />
        </div>
        <Skeleton className="h-72 rounded-card xl:w-90" />
      </div>
    </div>
  );
}
