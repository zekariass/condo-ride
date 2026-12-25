import type { LatLng } from "./api-types";

/** Pickup zone drawn around stops that allow pickup. Assumed platform default until pickup zones are configurable. */
export const PICKUP_RADIUS_M = 150;

const EARTH_RADIUS_M = 6_371_008.8;
const rad = (d: number) => (d * Math.PI) / 180;

export function haversineM(a: LatLng, b: LatLng): number {
  const dLat = rad(b.lat - a.lat);
  const dLng = rad(b.lng - a.lng);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * EARTH_RADIUS_M * Math.asin(Math.sqrt(h));
}

/** Closed ring approximating a circle, as `[lng, lat]` pairs for a GeoJSON Polygon. */
export function circleRing(center: LatLng, radiusM: number, steps = 48): [number, number][] {
  const ring: [number, number][] = [];
  const latScale = radiusM / 111_320;
  const lngScale = radiusM / (111_320 * Math.cos(rad(center.lat)));
  for (let i = 0; i <= steps; i++) {
    const a = (i / steps) * 2 * Math.PI;
    ring.push([center.lng + lngScale * Math.cos(a), center.lat + latScale * Math.sin(a)]);
  }
  return ring;
}
