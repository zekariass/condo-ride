"use client";

import "maplibre-gl/dist/maplibre-gl.css";

import type { Map as MapLibreMap, Marker } from "maplibre-gl";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";

import { ADDIS, loadMapLibre, MAP_STYLE } from "@/components/map/maplibre";
import type { Place } from "@/lib/api-types";
import { t } from "@/lib/strings";

import { pickupState } from "./place-badges";
import { pinElement } from "./pin";

/** A04 map: the places loaded in the list, coloured by pickup state. Clicking a pin opens the place. */
export function PlacesMap({ places, className = "" }: { places: Place[]; className?: string }) {
  const router = useRouter();
  const container = useRef<HTMLDivElement>(null);
  const map = useRef<MapLibreMap | null>(null);
  const markerClass = useRef<typeof Marker | null>(null);
  const markers = useRef<Marker[]>([]);
  const [status, setStatus] = useState<"loading" | "ready" | "failed">("loading");

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const ml = await loadMapLibre();
        if (cancelled || !container.current) return;
        markerClass.current = ml.Marker;
        const m = new ml.Map({ container: container.current, style: MAP_STYLE, center: ADDIS, zoom: 11.5, attributionControl: { compact: false } });
        map.current = m;
        m.addControl(new ml.NavigationControl({ showCompass: false }), "top-right");
        // The container is sized by flex layout, which can change after the map starts; keep the canvas in step.
        const observer = new ResizeObserver(() => m.resize());
        observer.observe(container.current);
        m.once("remove", () => observer.disconnect());
        const syncLabels = () => {
          if (container.current) container.current.dataset.labels = m.getZoom() >= 12 ? "on" : "off";
        };
        m.on("zoomend", syncLabels);
        m.on("load", () => {
          syncLabels();
          if (!cancelled) setStatus("ready");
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
    markers.current.forEach((mk) => mk.remove());
    markers.current = places.map((p) => {
      const el = pinElement(pickupState(p), p.nameEn);
      el.style.cursor = "pointer";
      el.title = p.nameEn;
      el.addEventListener("click", () => router.push(`/places/${encodeURIComponent(p.id)}`));
      return new MarkerCtor({ element: el, anchor: "bottom-left", offset: [-14, 0] }).setLngLat([p.location.lng, p.location.lat]).addTo(m);
    });
    if (places.length === 1) m.easeTo({ center: [places[0].location.lng, places[0].location.lat], zoom: 14, duration: 0 });
    if (places.length > 1) {
      const lngs = places.map((p) => p.location.lng);
      const lats = places.map((p) => p.location.lat);
      m.fitBounds(
        [
          [Math.min(...lngs), Math.min(...lats)],
          [Math.max(...lngs), Math.max(...lats)],
        ],
        { padding: { top: 50, bottom: 40, left: 40, right: 140 }, maxZoom: 15, duration: 0 },
      );
    }
  }, [status, places, router]);

  return (
    <div className={`relative overflow-hidden rounded-control border border-line bg-canvas ${className}`}>
      <div ref={container} className="group/map h-full w-full" role="region" aria-label={t.places.map.label} />
      {status !== "ready" ? (
        <div className="absolute inset-0 flex items-center justify-center p-6 text-center text-[13px] text-muted">
          {status === "failed" ? t.routes.map.unavailable : t.routes.map.loading}
        </div>
      ) : null}
    </div>
  );
}
