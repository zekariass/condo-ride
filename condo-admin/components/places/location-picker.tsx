"use client";

import "maplibre-gl/dist/maplibre-gl.css";

import type { GeoJSONSource, Map as MapLibreMap, Marker } from "maplibre-gl";
import { useEffect, useRef, useState } from "react";

import { ADDIS, loadMapLibre, MAP_STYLE } from "@/components/map/maplibre";
import type { LatLng } from "@/lib/api-types";
import { BRAND } from "@/lib/brand-colors";
import { circleRing, PICKUP_RADIUS_M } from "@/lib/geo";
import { t } from "@/lib/strings";

import { pinElement, type PickupStateLike } from "./pin";

type Props = {
  value: LatLng | null;
  onChange: (next: LatLng) => void;
  state: PickupStateLike;
  disabled?: boolean;
  className?: string;
};

const round6 = (n: number) => Math.round(n * 1e6) / 1e6;

/**
 * A04a location: click the map to place the pin, or drag it. The 150 m pickup radius is drawn for reference.
 * The parent owns the value (and the lat/lng inputs); the map follows it.
 */
export function LocationPicker({ value, onChange, state, disabled, className = "" }: Props) {
  const container = useRef<HTMLDivElement>(null);
  const map = useRef<MapLibreMap | null>(null);
  const marker = useRef<Marker | null>(null);
  const markerClass = useRef<typeof Marker | null>(null);
  const onChangeRef = useRef(onChange);
  const disabledRef = useRef(disabled);
  const [status, setStatus] = useState<"loading" | "ready" | "failed">("loading");

  useEffect(() => {
    onChangeRef.current = onChange;
    disabledRef.current = disabled;
  });

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const ml = await loadMapLibre();
        if (cancelled || !container.current) return;
        markerClass.current = ml.Marker;
        const m = new ml.Map({ container: container.current, style: MAP_STYLE, center: ADDIS, zoom: 12, attributionControl: { compact: false } });
        map.current = m;
        m.addControl(new ml.NavigationControl({ showCompass: false }), "top-right");
        // The container is sized by flex layout, which can change after the map starts; keep the canvas in step.
        const observer = new ResizeObserver(() => m.resize());
        observer.observe(container.current);
        m.once("remove", () => observer.disconnect());
        m.on("click", (e) => {
          if (!disabledRef.current) onChangeRef.current({ lat: round6(e.lngLat.lat), lng: round6(e.lngLat.lng) });
        });
        m.on("load", () => {
          if (cancelled) return;
          m.addSource("radius", { type: "geojson", data: { type: "FeatureCollection", features: [] } });
          m.addLayer({ id: "radius-fill", type: "fill", source: "radius", paint: { "fill-color": BRAND.teal, "fill-opacity": 0.1 } });
          m.addLayer({ id: "radius-line", type: "line", source: "radius", paint: { "line-color": BRAND.teal, "line-opacity": 0.5, "line-width": 1.5, "line-dasharray": [2, 2] } });
          setStatus("ready");
        });
      } catch {
        if (!cancelled) setStatus("failed");
      }
    })();
    return () => {
      cancelled = true;
      marker.current?.remove();
      marker.current = null;
      map.current?.remove();
      map.current = null;
    };
  }, []);

  // Pin, radius and camera follow the value.
  const lat = value?.lat;
  const lng = value?.lng;
  useEffect(() => {
    const m = map.current;
    const MarkerCtor = markerClass.current;
    if (status !== "ready" || !m || !MarkerCtor) return;
    const radius = m.getSource("radius") as GeoJSONSource | undefined;
    if (lat == null || lng == null) {
      marker.current?.remove();
      marker.current = null;
      radius?.setData({ type: "FeatureCollection", features: [] });
      return;
    }
    if (!marker.current) {
      const mk = new MarkerCtor({ element: pinElement(state, null, 36), anchor: "bottom", draggable: !disabled });
      mk.on("dragend", () => {
        const p = mk.getLngLat();
        onChangeRef.current({ lat: round6(p.lat), lng: round6(p.lng) });
      });
      marker.current = mk.setLngLat([lng, lat]).addTo(m);
      m.easeTo({ center: [lng, lat], zoom: Math.max(m.getZoom(), 15), duration: 0 });
    } else {
      marker.current.setLngLat([lng, lat]);
      if (!m.getBounds().contains([lng, lat])) m.easeTo({ center: [lng, lat], duration: 300 });
    }
    marker.current.setDraggable(!disabled);
    radius?.setData({
      type: "FeatureCollection",
      features: [{ type: "Feature", properties: {}, geometry: { type: "Polygon", coordinates: [circleRing({ lat, lng }, PICKUP_RADIUS_M)] } }],
    });
  }, [status, lat, lng, state, disabled]);

  return (
    <div className={`relative overflow-hidden rounded-control border border-line bg-canvas ${className}`}>
      <div ref={container} className="h-full w-full cursor-crosshair" role="region" aria-label={t.places.location.title} />
      {status === "ready" && !disabled ? (
        <span className="pointer-events-none absolute top-2 left-2 rounded-md bg-ink px-2 py-1 text-[11px] font-semibold text-white">
          {value ? t.places.location.dragHint : t.places.location.pickHint}
        </span>
      ) : null}
      {status !== "ready" ? (
        <div className="absolute inset-0 flex items-center justify-center p-6 text-center text-[13px] text-muted">
          {status === "failed" ? t.routes.map.unavailable : t.routes.map.loading}
        </div>
      ) : null}
    </div>
  );
}
