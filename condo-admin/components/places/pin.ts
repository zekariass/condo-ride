import type { PickupState } from "./place-badges";

export type PickupStateLike = PickupState;

/** What a pin says by its colour: the pickup state of a place, or `alert` for a ride that needs someone now. */
export type PinState = PickupState | "alert";

const PIN_CLASS: Record<PinState, string> = { pickup: "text-teal", check: "text-amber", dropoff: "text-muted", alert: "text-danger" };

/** A map pin as a DOM element (MapLibre markers). Colour comes from token classes; the label hides when zoomed out. */
export function pinElement(state: PinState, label: string | null, size = 28) {
  const el = document.createElement("div");
  el.className = "flex items-center gap-1";
  el.innerHTML = `<svg width="${size}" height="${size}" viewBox="0 0 24 24" aria-hidden="true" class="${PIN_CLASS[state]} drop-shadow"><path d="M12 2a8 8 0 0 0-8 8c0 5 5.5 10.2 7.4 11.8a1 1 0 0 0 1.2 0C14.5 20.2 20 15 20 10a8 8 0 0 0-8-8z" fill="currentColor" stroke="white" stroke-width="1.5"/><circle cx="12" cy="10" r="3" fill="white"/></svg>`;
  if (label) {
    const span = document.createElement("span");
    span.className =
      "rounded-md bg-white px-1.5 py-0.5 text-[11px] font-semibold text-ink shadow-card whitespace-nowrap group-data-[labels=off]/map:hidden";
    span.textContent = label;
    el.append(span);
  }
  return el;
}
