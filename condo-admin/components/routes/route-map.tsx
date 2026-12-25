"use client";

import "maplibre-gl/dist/maplibre-gl.css";

import type { GeoJSONSource, Map as MapLibreMap, Marker } from "maplibre-gl";
import { useEffect, useRef, useState } from "react";

import { ADDIS, loadMapLibre, MAP_STYLE } from "@/components/map/maplibre";
import type { LatLng, LineString } from "@/lib/api-types";
import { BRAND } from "@/lib/brand-colors";
import { circleRing, PICKUP_RADIUS_M } from "@/lib/geo";
import { t } from "@/lib/strings";

export type MapStop = { key: string; seq: number; name: string; location: LatLng; pickup: boolean };

type Props = {
  stops: MapStop[];
  /** Routed line (saved version or preview). Without it the stops are joined by a dashed draft line. */
  line: LineString | null;
  /** STRAIGHT_LINE fallback lines are dashed too. */
  straight: boolean;
  className?: string;
};

const LABEL_MIN_ZOOM = 12.5;

function markerElement(stop: MapStop, last: boolean) {
  const el = document.createElement("div");
  el.className = "flex items-center gap-1.5 pointer-events-none";
  const dot = document.createElement("span");
  dot.className = `flex size-7 items-center justify-center rounded-full border-2 border-white text-xs font-bold shadow-card ${last ? "bg-amber text-ink" : "bg-teal text-white"}`;
  dot.textContent = String(stop.seq);
  const label = document.createElement("span");
  // Names hide when zoomed out (see the zoom listener) so the numbered dots stay readable.
  label.className = "rounded-md bg-white px-1.5 py-0.5 text-[11px] font-semibold text-ink shadow-card whitespace-nowrap group-data-[labels=off]/map:hidden";
  label.textContent = stop.name;
  el.append(dot, label);
  return el;
}

/**
 * A03 route map (MapLibre GL JS, decision W-10): numbered stop markers, the pickup zone around pickup stops
 * and the route line. Client-only; the library loads after mount.
 */
export function RouteMap({ stops, line, straight, className = "" }: Props) {
  const container = useRef<HTMLDivElement>(null);
  const map = useRef<MapLibreMap | null>(null);
  const markers = useRef<Marker[]>([]);
  const markerClass = useRef<typeof Marker | null>(null);
  const [status, setStatus] = useState<"loading" | "ready" | "failed">("loading");

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const ml = await loadMapLibre();
        if (cancelled || !container.current) return;
        markerClass.current = ml.Marker;
        const m = new ml.Map({
          container: container.current,
          style: MAP_STYLE,
          center: ADDIS,
          zoom: 11.5,
          attributionControl: { compact: false },
          cooperativeGestures: false,
        });
        map.current = m;
        m.addControl(new ml.NavigationControl({ showCompass: false }), "top-right");
        const syncLabels = () => {
          if (container.current) container.current.dataset.labels = m.getZoom() >= LABEL_MIN_ZOOM ? "on" : "off";
        };
        m.on("zoomend", syncLabels);
        m.on("load", syncLabels);
        m.on("load", () => {
          if (cancelled) return;
          m.addSource("zones", { type: "geojson", data: { type: "FeatureCollection", features: [] } });
          m.addSource("route", { type: "geojson", data: { type: "FeatureCollection", features: [] } });
          m.addLayer({ id: "zones-fill", type: "fill", source: "zones", paint: { "fill-color": BRAND.teal, "fill-opacity": 0.12 } });
          m.addLayer({
            id: "zones-line",
            type: "line",
            source: "zones",
            paint: { "line-color": BRAND.teal, "line-opacity": 0.55, "line-width": 1.5, "line-dasharray": [2, 2] },
          });
          m.addLayer({
            id: "route-solid",
            type: "line",
            source: "route",
            filter: ["==", ["get", "dashed"], false],
            layout: { "line-cap": "round", "line-join": "round" },
            paint: { "line-color": BRAND.teal, "line-width": 5 },
          });
          m.addLayer({
            id: "route-dashed",
            type: "line",
            source: "route",
            filter: ["==", ["get", "dashed"], true],
            layout: { "line-cap": "round", "line-join": "round" },
            paint: { "line-color": BRAND.teal, "line-width": 4, "line-opacity": 0.75, "line-dasharray": [1.5, 1.5] },
          });
          setStatus("ready");
        });
      } catch {
        if (!cancelled) setStatus("failed");
      }
    })();
    return () => {
      cancelled = true;
      markers.current.forEach((mk) => mk.remove());
      markers.current = [];
      map.current?.remove();
      map.current = null;
      // Next keeps a left page and shows it again with a new map: that map must report ready to get its pins.
      setStatus("loading");
    };
  }, []);

  useEffect(() => {
    const m = map.current;
    const MarkerCtor = markerClass.current;
    if (status !== "ready" || !m || !MarkerCtor) return;

    const coords: [number, number][] = line?.coordinates?.length
      ? line.coordinates.map(([lng, lat]) => [lng, lat] as [number, number])
      : stops.map((s) => [s.location.lng, s.location.lat]);
    const dashed = !line?.coordinates?.length || straight;
    (m.getSource("route") as GeoJSONSource | undefined)?.setData({
      type: "FeatureCollection",
      features: coords.length >= 2 ? [{ type: "Feature", properties: { dashed }, geometry: { type: "LineString", coordinates: coords } }] : [],
    });
    (m.getSource("zones") as GeoJSONSource | undefined)?.setData({
      type: "FeatureCollection",
      features: stops
        .filter((s) => s.pickup)
        .map((s) => ({ type: "Feature", properties: {}, geometry: { type: "Polygon", coordinates: [circleRing(s.location, PICKUP_RADIUS_M)] } })),
    });

    markers.current.forEach((mk) => mk.remove());
    markers.current = stops.map((s, i) =>
      new MarkerCtor({ element: markerElement(s, i === stops.length - 1 && stops.length > 1), anchor: "left", offset: [-14, 0] })
        .setLngLat([s.location.lng, s.location.lat])
        .addTo(m),
    );

    const pts = [...coords, ...stops.map((s) => [s.location.lng, s.location.lat] as [number, number])];
    if (pts.length === 1) m.easeTo({ center: pts[0], zoom: 14, duration: 0 });
    if (pts.length > 1) {
      const lngs = pts.map((p) => p[0]);
      const lats = pts.map((p) => p[1]);
      m.fitBounds(
        [
          [Math.min(...lngs), Math.min(...lats)],
          [Math.max(...lngs), Math.max(...lats)],
        ],
        { padding: { top: 40, bottom: 40, left: 40, right: 60 }, maxZoom: 15, duration: 0 },
      );
    }
  }, [status, stops, line, straight]);

  return (
    <div className={`relative overflow-hidden rounded-control border border-line bg-canvas ${className}`}>
      {/* Sized with h-full/w-full: MapLibre sets `.maplibregl-map { position: relative }` on this element. */}
      <div ref={container} className="group/map h-full w-full" role="region" aria-label={t.routes.map.label} />
      {status !== "ready" ? (
        <div className="absolute inset-0 flex items-center justify-center p-6 text-center text-[13px] text-muted">
          {status === "failed" ? t.routes.map.unavailable : t.routes.map.loading}
        </div>
      ) : null}
      {status === "ready" && stops.some((s) => s.pickup) ? (
        <span className="pointer-events-none absolute bottom-8 left-2 rounded-md bg-white/90 px-2 py-1 text-[11px] font-medium text-teal-dark shadow-card">
          {t.routes.map.pickupRadius(PICKUP_RADIUS_M)}
        </span>
      ) : null}
    </div>
  );
}
