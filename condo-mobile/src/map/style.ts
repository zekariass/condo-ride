/**
 * The map in the colours of Figma P03: quiet land, white roads, soft green parks and grey names, so that stops and
 * cars stand out. Data: OpenStreetMap in the OpenMapTiles schema, by default from OpenFreeMap, which is free, also for
 * commercial use, but promises no availability: production can point the two addresses at a service of its own (W-21).
 */
import type { StyleSpecification } from '@maplibre/maplibre-react-native';

import type { Language } from '@/lib/format';
import { mapColors as c } from '@/theme/tokens';

const TILES = process.env.EXPO_PUBLIC_MAP_TILES_URL || 'https://tiles.openfreemap.org/planet';
const GLYPHS = process.env.EXPO_PUBLIC_MAP_GLYPHS_URL || 'https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf';

/** Has Ethiopic letters too. */
export const MAP_FONT = ['Noto Sans Bold'];

type Layer = StyleSpecification['layers'][number];
type Width = [zoom: number, px: number][];

/** Wider when closer. An expression, which the layer's type does not follow. */
const width = (stops: Width, extra = 0) =>
  ['interpolate', ['exponential', 1.5], ['zoom'], ...stops.flatMap(([zoom, px]) => [zoom, px + extra])] as unknown as number;

/** Drawn from the smallest to the largest: the casing of all of them first, so that crossings stay open. */
const ROADS: { id: string; classes: string[]; from: number; stops: Width }[] = [
  { id: 'minor', classes: ['minor', 'service'], from: 13, stops: [[13, 1], [15, 4], [18, 18]] },
  { id: 'middle', classes: ['tertiary', 'secondary'], from: 10, stops: [[10, 0.8], [13, 4], [15, 8], [18, 28]] },
  { id: 'main', classes: ['primary', 'trunk', 'motorway'], from: 7, stops: [[7, 0.8], [11, 3], [13, 6.5], [15, 12], [18, 36]] },
];

const road = ({ id, classes, from, stops }: (typeof ROADS)[number], casing: boolean): Layer =>
  ({
    id: casing ? `${id}-casing` : id,
    type: 'line',
    source: 'osm',
    'source-layer': 'transportation',
    minzoom: from,
    filter: ['all', ['match', ['get', 'class'], classes, true, false], ['!=', ['get', 'brunnel'], 'tunnel']],
    layout: { 'line-cap': 'round', 'line-join': 'round' },
    paint: { 'line-color': casing ? c.roadEdge : c.road, 'line-width': width(stops, casing ? 1.5 : 0) },
  }) as Layer;

/** Low data: only the ground. Nothing of it is downloaded, letters neither, so no layer over it may write any. */
export const emptyStyle: StyleSpecification = { version: 8, sources: {}, layers: [{ id: 'land', type: 'background', paint: { 'background-color': c.land } }] };

/** Names in the person's language, as far as the map has them. */
export function mapStyle(language: Language): StyleSpecification {
  const name = language === 'am' ? ['coalesce', ['get', 'name:am'], ['get', 'name']] : ['coalesce', ['get', 'name:en'], ['get', 'name:latin'], ['get', 'name']];
  const label = { 'text-field': name, 'text-font': MAP_FONT, 'text-max-width': 8 };
  const halo = { 'text-color': c.label, 'text-halo-color': c.land, 'text-halo-width': 1.2 };
  return {
    version: 8,
    sources: { osm: { type: 'vector', url: TILES } },
    glyphs: GLYPHS,
    layers: [
      { id: 'land', type: 'background', paint: { 'background-color': c.land } },
      { id: 'green', type: 'fill', source: 'osm', 'source-layer': 'landcover', filter: ['match', ['get', 'class'], ['wood', 'grass'], true, false], paint: { 'fill-color': c.green, 'fill-opacity': 0.55 } },
      { id: 'park', type: 'fill', source: 'osm', 'source-layer': 'park', paint: { 'fill-color': c.green } },
      { id: 'water', type: 'fill', source: 'osm', 'source-layer': 'water', paint: { 'fill-color': c.water } },
      { id: 'river', type: 'line', source: 'osm', 'source-layer': 'waterway', minzoom: 11, paint: { 'line-color': c.water, 'line-width': 1.5 } },
      { id: 'building', type: 'fill', source: 'osm', 'source-layer': 'building', minzoom: 13, paint: { 'fill-color': c.building } },
      { id: 'rail', type: 'line', source: 'osm', 'source-layer': 'transportation', minzoom: 11, filter: ['match', ['get', 'class'], ['rail', 'transit'], true, false], paint: { 'line-color': c.roadEdge, 'line-width': 2 } },
      ...ROADS.map((one) => road(one, true)),
      ...ROADS.map((one) => road(one, false)),
      {
        id: 'road-name',
        type: 'symbol',
        source: 'osm',
        'source-layer': 'transportation_name',
        minzoom: 14,
        layout: { ...label, 'symbol-placement': 'line', 'text-size': 10 },
        paint: halo,
      },
      {
        id: 'area-name',
        type: 'symbol',
        source: 'osm',
        'source-layer': 'place',
        minzoom: 9,
        filter: ['match', ['get', 'class'], ['suburb', 'quarter', 'neighbourhood', 'town', 'village'], true, false],
        layout: { ...label, 'text-size': 10, 'text-letter-spacing': 0.08, 'text-transform': 'uppercase', 'text-padding': 12 },
        paint: halo,
      },
      { id: 'city-name', type: 'symbol', source: 'osm', 'source-layer': 'place', maxzoom: 10, filter: ['==', ['get', 'class'], 'city'], layout: { ...label, 'text-size': 14 }, paint: halo },
    ] as Layer[],
  };
}
