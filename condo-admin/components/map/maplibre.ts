import type { StyleSpecification } from "maplibre-gl";

/** Free OSM raster tiles with attribution; set NEXT_PUBLIC_MAP_STYLE_URL to a hosted style for production. */
export const OSM_STYLE: StyleSpecification = {
  version: 8,
  sources: {
    osm: {
      type: "raster",
      tiles: ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
      tileSize: 256,
      maxzoom: 19,
      attribution: '© <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noreferrer">OpenStreetMap</a> contributors',
    },
  },
  layers: [{ id: "osm", type: "raster", source: "osm" }],
};

export const MAP_STYLE: string | StyleSpecification = process.env.NEXT_PUBLIC_MAP_STYLE_URL || OSM_STYLE;

/** Addis Ababa, `[lng, lat]`. */
export const ADDIS: [number, number] = [38.7895, 9.0108];

/**
 * Loads MapLibre GL JS in the browser. The worker is served from /vendor (scripts/copy-map-worker.mjs) because the
 * bundler cannot inline it.
 */
export async function loadMapLibre() {
  const ml = await import("maplibre-gl");
  ml.setWorkerUrl(new URL("/vendor/maplibre-gl-worker.mjs", window.location.origin).href);
  return ml;
}
