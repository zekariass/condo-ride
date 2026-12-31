/** Pickup from the passenger's block instead of the stop: how far it may be, and when the driver is there. */
import type { BlockPickup, BlockPickupOffer, Booking } from '@/api/booking-types';
import type { Language } from '@/lib/format';
import { distanceM, type Spot } from '@/map/geo';
import { nameOf } from '@/trips/texts';

/** The server's limit. */
export const BLOCK_LENGTH = 40;
/** The server measures on the globe, this phone on a flat city: between the two the phone says no first. */
const CAUTION = 1.005;

export function tooFar(block: Spot, stop: Spot, offer: Pick<BlockPickupOffer, 'maxDistanceMetres'>): boolean {
  return distanceM(block, stop) * CAUTION > offer.maxDistanceMetres;
}

/** What was chosen, as long as the ride still offers it and the stop is near enough. */
export function blockFor(block: BlockPickup | null, stop: Spot, offer: BlockPickupOffer | null | undefined): BlockPickup | null {
  return block && offer && !tooFar(block.location, stop, offer) ? block : null;
}

/** The driver comes to the block before the stop. */
export const atBlock = (stopAt: string, offer: Pick<BlockPickupOffer, 'minutesBefore'>): string => new Date(Date.parse(stopAt) - offer.minutesBefore * 60_000).toISOString();

export function sameBlock(a: BlockPickup | null | undefined, b: BlockPickup | null | undefined): boolean {
  if (!a || !b) return !a && !b;
  return a.label === b.label && a.location.lat === b.location.lat && a.location.lng === b.location.lng;
}

/** On its way to the next screen; the answer to `blockOf`. */
export const blockParams = (block: BlockPickup | null): { block?: string; blockLat?: string; blockLng?: string } =>
  block ? { block: block.label, blockLat: String(block.location.lat), blockLng: String(block.location.lng) } : {};

export function blockOf({ block, blockLat, blockLng }: { block?: string; blockLat?: string; blockLng?: string }): BlockPickup | null {
  const location = { lat: Number(blockLat), lng: Number(blockLng) };
  return block && blockLat && blockLng && Number.isFinite(location.lat) && Number.isFinite(location.lng) ? { label: block, location } : null;
}

/** Where they get on: their block, or the stop. */
export const pickupName = ({ blockPickup, pickup }: Pick<Booking, 'blockPickup' | 'pickup'>, language: Language): string => blockPickup?.label ?? nameOf(pickup, language);
