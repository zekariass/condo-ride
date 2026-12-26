import { TwoLines } from "@/components/payments/parts";
import type { PeakDemandRow } from "@/lib/api-types-m5";
import { DIRECTION_LABEL } from "@/lib/strings";

type RouteLine = Pick<PeakDemandRow["route"], "code" | "nameEn" | "directionType">;

export const RouteName = ({ route }: { route: RouteLine }) => <TwoLines top={route.nameEn} sub={`${route.code} · ${DIRECTION_LABEL[route.directionType]}`} />;

type End = { nameEn: string; nameAm: string };

export const Way = ({ origin, destination }: { origin: End; destination: End }) => (
  <TwoLines top={`${origin.nameEn} → ${destination.nameEn}`} sub={<span lang="am">{`${origin.nameAm} → ${destination.nameAm}`}</span>} />
);
