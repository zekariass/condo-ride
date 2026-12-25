import type { Place, PlaceStatus, PlaceType } from "@/lib/api-types";
import { PLACE_STATUS_LABEL, PLACE_TYPE_LABEL, t } from "@/lib/strings";

const badge = "inline-flex shrink-0 items-center gap-1 rounded-md px-1.5 py-1 text-[11px] leading-none font-semibold";

const TYPE_STYLE: Record<PlaceType, string> = {
  HUB: "bg-teal-bg text-teal-dark",
  LANDMARK: "bg-teal-light/60 text-teal-dark",
  DESTINATION: "bg-amber-light text-amber-dark",
  STOP: "bg-canvas text-muted",
};

export function PlaceTypeBadge({ type }: { type: PlaceType }) {
  return <span className={`${badge} ${TYPE_STYLE[type]}`}>{PLACE_TYPE_LABEL[type]}</span>;
}

const STATUS_STYLE: Record<PlaceStatus, string> = {
  ACTIVE: "bg-success-light text-success",
  DRAFT: "bg-canvas text-muted",
  SUSPENDED: "bg-danger-light text-danger",
  RETIRED: "bg-line text-muted",
};

export function PlaceStatusBadge({ status }: { status: PlaceStatus }) {
  return (
    <span className={`${badge} ${STATUS_STYLE[status]}`}>
      <span className="size-1.5 rounded-full bg-current" aria-hidden />
      {PLACE_STATUS_LABEL[status]}
    </span>
  );
}

export type PickupState = "pickup" | "check" | "dropoff";

/** Pickup needs both the place's own flag and a recorded compliance check (REG-04). */
export function pickupState(p: Pick<Place, "pickupAllowed" | "complianceCheckedAt">): PickupState {
  if (p.pickupAllowed && p.complianceCheckedAt) return "pickup";
  if (!p.complianceCheckedAt) return "check";
  return "dropoff";
}

export function PickupBadge({ place }: { place: Pick<Place, "pickupAllowed" | "complianceCheckedAt"> }) {
  const state = pickupState(place);
  if (state === "pickup") return <span className={`${badge} bg-success-light text-success`}>{t.places.badges.pickup}</span>;
  if (state === "check") return <span className={`${badge} bg-amber-light text-amber-dark`}>{t.places.badges.checkNeeded}</span>;
  return <span className={`${badge} bg-canvas text-muted`}>{t.places.badges.dropoffOnly}</span>;
}
