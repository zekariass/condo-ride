"use client";

import "maplibre-gl/dist/maplibre-gl.css";

import type { Map as MapLibreMap, Marker } from "maplibre-gl";
import { useEffect, useRef, useState } from "react";

import { ADDIS, loadMapLibre, MAP_STYLE } from "@/components/map/maplibre";
import { pinElement, type PinState } from "@/components/places/pin";
import type { LiveRide } from "@/lib/api-types-m3c";
import { ATTENTION_LABEL, t } from "@/lib/strings";

function pinState({ attention, position }: LiveRide): PinState {
  if (attention === "OVERDUE") return "alert";
  if (attention === "LATE_START") return "check";
  return attention === "STALE_POSITION" || position?.stale ? "dropoff" : "pickup";
}

const LABEL_MIN_ZOOM = 11;

type Props = { rides: LiveRide[]; selectedId: string | null; onSelect: (rideId: string) => void; className?: string };

/**
 * The vehicles that sent a position. The view fits them once, then stays where the person put it: a refresh moves the
 * pins, not the map. Selecting a ride brings its pin into view.
 */
export function LiveMap({ rides, selectedId, onSelect, className = "" }: Props) {
  const container = useRef<HTMLDivElement>(null);
  // The map itself is the state: it is a new one after this page was hidden and shown again, and needs its pins then.
  const [loaded, setLoaded] = useState<{ map: MapLibreMap; Marker: typeof Marker } | null>(null);
  const [failed, setFailed] = useState(false);
  const fitted = useRef<MapLibreMap | null>(null);
  const select = useRef(onSelect);

  useEffect(() => {
    select.current = onSelect;
  }, [onSelect]);

  useEffect(() => {
    let cancelled = false;
    let map: MapLibreMap | null = null;
    let observer: ResizeObserver | null = null;
    (async () => {
      try {
        const ml = await loadMapLibre();
        const el = container.current;
        if (cancelled || !el) return;
        const m = new ml.Map({ container: el, style: MAP_STYLE, center: ADDIS, zoom: 11.5, attributionControl: { compact: false } });
        map = m;
        m.addControl(new ml.NavigationControl({ showCompass: false }), "top-right");
        observer = new ResizeObserver(() => m.resize());
        observer.observe(el);
        const syncLabels = () => {
          el.dataset.labels = m.getZoom() >= LABEL_MIN_ZOOM ? "on" : "off";
        };
        m.on("zoomend", syncLabels);
        m.on("load", () => {
          syncLabels();
          if (!cancelled) setLoaded({ map: m, Marker: ml.Marker });
        });
      } catch {
        if (!cancelled) setFailed(true);
      }
    })();
    return () => {
      cancelled = true;
      observer?.disconnect();
      map?.remove();
      setLoaded(null);
    };
  }, []);

  useEffect(() => {
    if (!loaded) return;
    const { map, Marker } = loaded;
    const at = rides.flatMap((r) => (r.position ? [{ r, lngLat: [r.position.lng, r.position.lat] as [number, number] }] : []));
    const markers = at.map(({ r, lngLat }) => {
      const selected = r.ride.id === selectedId;
      const el = pinElement(pinState(r), `${r.ride.route.code} · ${r.ride.vehicle.plate}`, selected ? 40 : 28);
      el.dataset.ride = r.ride.id;
      el.style.cursor = "pointer";
      if (selected) el.style.zIndex = "1";
      el.title = [r.ride.route.nameEn, r.attention ? ATTENTION_LABEL[r.attention] : null].filter(Boolean).join(" · ");
      el.addEventListener("click", () => select.current(r.ride.id));
      return new Marker({ element: el, anchor: "bottom-left", offset: [selected ? -20 : -14, 0] }).setLngLat(lngLat).addTo(map);
    });
    if (at.length && fitted.current !== map) {
      fitted.current = map;
      const lngs = at.map((p) => p.lngLat[0]);
      const lats = at.map((p) => p.lngLat[1]);
      map.fitBounds(
        [
          [Math.min(...lngs), Math.min(...lats)],
          [Math.max(...lngs), Math.max(...lats)],
        ],
        { padding: { top: 50, bottom: 40, left: 40, right: 140 }, maxZoom: 14, duration: 0 },
      );
    }
    return () => markers.forEach((m) => m.remove());
  }, [loaded, rides, selectedId]);

  const position = rides.find((r) => r.ride.id === selectedId)?.position;
  const latest = useRef(position);
  useEffect(() => {
    latest.current = position;
  }, [position]);
  useEffect(() => {
    const p = latest.current;
    if (loaded && selectedId && p && !loaded.map.getBounds().contains([p.lng, p.lat])) loaded.map.easeTo({ center: [p.lng, p.lat], duration: 400 });
  }, [loaded, selectedId]);

  return (
    <div className={`relative overflow-hidden rounded-control border border-line bg-canvas ${className}`}>
      <div ref={container} className="group/map h-full w-full" role="region" aria-label={t.liveMap.map.label} />
      {!loaded ? (
        <div className="absolute inset-0 flex items-center justify-center p-6 text-center text-[13px] text-muted">{failed ? t.routes.map.unavailable : t.routes.map.loading}</div>
      ) : null}
    </div>
  );
}
