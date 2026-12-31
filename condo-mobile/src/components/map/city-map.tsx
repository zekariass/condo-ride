/**
 * The live map of Figma P03: stops, cars on their way and the passenger. With `way` it is the map of one ride (P05–P12,
 * D02–D06): the part ahead, the part behind it, and its ends. Fills its parent, behind everything else.
 */
import { useEffect, useImperativeHandle, useMemo, useRef, useState, type Ref } from 'react';
import { StyleSheet, useWindowDimensions, View } from 'react-native';
import { Camera, GeoJSONSource, Layer, Map, Marker, type CameraRef, type MapRef, type ViewPadding, type ViewStateChangeEvent } from '@maplibre/maplibre-react-native';

import { AppText, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { cameraFor, circle, namedStops, ZOOM, type Box, type Line, type Spot } from '@/map/geo';
import { emptyStyle, MAP_FONT, mapStyle } from '@/map/style';
import { useLowData } from '@/storage/low-data';
import { colors, mapColors, shadow, spacing } from '@/theme/tokens';

export interface MapStop extends Spot {
  id: string;
  name: string;
  /** The vehicle has left it. */
  behind?: boolean;
}

export interface MapCar extends Spot {
  id: string;
  /** Degrees from north; null when it is not known. */
  heading: number | null;
  label: string;
  /** The one ride this map is about. */
  main?: boolean;
  /** Beside it, for example how many minutes it still needs. */
  tag?: string;
}

export interface MapEnd extends Spot {
  /** Without one it is only marked. */
  name?: string;
  detail?: string;
  /** `next`: the stop everybody waits for, in amber. `own`: where the passenger gets on. */
  mark?: 'next' | 'own';
}

/** A block where somebody is collected instead of at the stop. */
export interface MapHome extends Spot {
  id: string;
  label: string;
}

/** From where to where; the stops in between are only marked. */
export interface MapWay {
  line: Line;
  /** Driven already. */
  behind?: Line;
  from?: MapEnd;
  to?: MapEnd;
}

export interface CityMapRef {
  show: (box: Box) => void;
  /** Where the map comes from, which its makers ask to be told. */
  about: () => void;
  /** What is in the middle now; null when the map does not say. */
  middle: () => Promise<Spot | null>;
}

const points = (spots: (Spot & { name?: string; behind?: boolean })[]): GeoJSON.FeatureCollection => ({
  type: 'FeatureCollection',
  features: spots.map(({ lat, lng, name, behind }) => ({ type: 'Feature', geometry: { type: 'Point', coordinates: [lng, lat] }, properties: { name: name ?? '', behind: !!behind } })),
});

/** A line without two points is no line to the map. */
const path = (line?: Line): GeoJSON.FeatureCollection => ({
  type: 'FeatureCollection',
  features: line && line.length > 1 ? [{ type: 'Feature', geometry: { type: 'LineString', coordinates: line }, properties: {} }] : [],
});

type MapView = ReturnType<typeof cameraFor>;

const ROUND = { 'line-cap': 'round', 'line-join': 'round' } as const;

export function CityMap({ ref, height, start, covered, stops, way, cars, me, walk, homes, reach, streets, onCar, onMoved, onMiddle }: {
  ref?: Ref<CityMapRef>;
  height: number;
  /** What is seen first; later the names are written towards its middle. */
  start: Box;
  /** The part of the map under other things. */
  covered: Required<ViewPadding>;
  stops: MapStop[];
  way?: MapWay;
  cars: MapCar[];
  me?: Spot | null;
  /** What `me` still has to walk. Given, also as null, `me` is a passenger on their way: in blue. */
  walk?: Line | null;
  homes?: MapHome[];
  /** Around a place, as far as somebody comes. */
  reach?: Spot & { metres: number };
  onCar?: (id: string) => void;
  /** The person moved the map: from then on it stays where they put it. */
  onMoved?: () => void;
  /** Also with "Use less data": without streets nobody finds a place on it. */
  streets?: boolean;
  /** What is in the middle, while the map moves and when it rests. `moved`: by the person. */
  onMiddle?: (middle: Spot, moved: boolean) => void;
}) {
  const { language } = useI18n();
  const map = useRef<MapRef>(null);
  const camera = useRef<CameraRef>(null);
  const { width } = useWindowDimensions();
  const middle = (start[0] + start[2]) / 2;
  const [first] = useState(() => cameraFor(start, { width, height }, covered));
  // The phone knows its camera only once the map is there.
  const drawn = useRef(false);
  /** Where the map was told to be; null once the person moved it. */
  const asked = useRef<MapView | null>(first);
  const check = useRef<ReturnType<typeof setTimeout>>(undefined);
  useEffect(() => () => clearTimeout(check.current), []);
  const low = useLowData() && !streets;
  const style = useMemo(() => (low ? emptyStyle : mapStyle(language)), [low, language]);
  /** What the map was last told to show: the names on a map without streets are chosen for it. */
  const [seen, setSeen] = useState(start);
  const named = useMemo(() => (low && !way ? namedStops(stops, seen) : []), [low, way, stops, seen]);
  const stopData = useMemo(() => points(stops), [stops]);
  const wayData = useMemo(() => path(way?.line), [way?.line]);
  const behindData = useMemo(() => path(way?.behind), [way?.behind]);
  const walkData = useMemo(() => path(walk ?? undefined), [walk]);
  const reachData = useMemo<GeoJSON.FeatureCollection>(
    () => ({ type: 'FeatureCollection', features: reach ? [{ type: 'Feature', geometry: { type: 'Polygon', coordinates: [circle(reach, reach.metres)] }, properties: {} }] : [] }),
    [reach],
  );
  const meColor = walk === undefined ? colors.teal : mapColors.me;
  const meData = useMemo(() => points(me ? [me] : []), [me]);

  // A map behind another screen has no size, and the phone works a wrong zoom out of that: looked at again until it is right.
  const go = (view: MapView, duration: number, again = 12) => {
    if (duration > 0) void camera.current?.easeTo({ ...view, duration });
    else void camera.current?.jumpTo(view);
    clearTimeout(check.current);
    check.current = setTimeout(() => {
      void map.current?.getZoom().then(
        (zoom) => {
          if (asked.current === view && again > 0 && Math.abs(zoom - view.zoom) > 0.05) go(view, 0, again - 1);
        },
        () => undefined,
      );
    }, duration + 250);
  };

  useImperativeHandle(ref, () => ({
    show: (box) => {
      asked.current = cameraFor(box, { width, height }, covered);
      setSeen(box);
      if (drawn.current) go(asked.current, 700);
    },
    about: () => void map.current?.showAttribution(),
    middle: async () => {
      const at = await map.current?.getCenter().catch(() => undefined);
      return at ? { lat: at[1], lng: at[0] } : null;
    },
  }));

  const middleOf = ({ nativeEvent: { center, userInteraction } }: { nativeEvent: ViewStateChangeEvent }) => onMiddle?.({ lat: center[1], lng: center[0] }, userInteraction);

  return (
    <Map
      ref={map}
      style={StyleSheet.absoluteFill}
      mapStyle={style}
      logo={false}
      attribution={false}
      compass={false}
      touchPitch={false}
      touchRotate={false}
      onDidFinishLoadingStyle={() => {
        drawn.current = true;
        if (asked.current) go(asked.current, 0);
      }}
      onRegionWillChange={({ nativeEvent }) => {
        if (!nativeEvent.userInteraction) return;
        asked.current = null;
        onMoved?.();
      }}
      onRegionIsChanging={onMiddle ? middleOf : undefined}
      onRegionDidChange={onMiddle ? middleOf : undefined}>
      <Camera ref={camera} initialViewState={first} minZoom={ZOOM.min} maxZoom={ZOOM.max} />
      {reach ? (
        <GeoJSONSource key="reach" id="reach" data={reachData}>
          <Layer id="reach-area" type="fill" paint={{ 'fill-color': colors.teal, 'fill-opacity': 0.1 }} />
          <Layer id="reach-edge" type="line" paint={{ 'line-color': colors.teal, 'line-opacity': 0.6, 'line-width': 1.5, 'line-dasharray': [3, 3] }} />
        </GeoJSONSource>
      ) : null}
      {way ? (
        <GeoJSONSource key="behind" id="behind" data={behindData}>
          <Layer id="behind-edge" type="line" layout={ROUND} paint={{ 'line-color': colors.white, 'line-width': 10 }} />
          <Layer id="behind-line" type="line" layout={ROUND} paint={{ 'line-color': mapColors.behind, 'line-width': 6 }} />
        </GeoJSONSource>
      ) : null}
      {way ? (
        <GeoJSONSource key="way" id="way" data={wayData}>
          <Layer id="way-edge" type="line" layout={ROUND} paint={{ 'line-color': colors.white, 'line-width': 10 }} />
          <Layer id="way-line" type="line" layout={ROUND} paint={{ 'line-color': colors.teal, 'line-width': 6 }} />
        </GeoJSONSource>
      ) : null}
      {way ? (
        <GeoJSONSource key="passed" id="passed" data={stopData}>
          <Layer id="passed-stop" type="circle" paint={{ 'circle-radius': 4, 'circle-color': colors.white, 'circle-stroke-width': 3, 'circle-stroke-color': ['case', ['get', 'behind'], mapColors.behind, colors.teal] }} />
        </GeoJSONSource>
      ) : (
        <GeoJSONSource key="stops" id="stops" data={stopData}>
          <Layer id="stop" type="circle" paint={{ 'circle-radius': ['interpolate', ['linear'], ['zoom'], 10, 5, 13, 9], 'circle-color': colors.teal }} />
          <Layer id="stop-centre" type="circle" paint={{ 'circle-radius': ['interpolate', ['linear'], ['zoom'], 10, 2, 13, 3.5], 'circle-color': colors.white }} />
          {low ? null : (
            <Layer
              id="stop-name"
              type="symbol"
              minzoom={12.5}
              layout={{ 'text-field': ['get', 'name'], 'text-font': MAP_FONT, 'text-size': 11, 'text-anchor': 'top', 'text-offset': [0, 1], 'text-optional': true }}
              paint={{ 'text-color': colors.tealDark, 'text-halo-color': mapColors.land, 'text-halo-width': 1.5 }}
            />
          )}
        </GeoJSONSource>
      )}
      {walk === undefined ? null : (
        <GeoJSONSource key="walk" id="walk" data={walkData}>
          {/* Round ends on dashes without a length: dots. */}
          <Layer id="walk-line" type="line" layout={ROUND} paint={{ 'line-color': mapColors.me, 'line-width': 4, 'line-dasharray': [0, 2] }} />
        </GeoJSONSource>
      )}
      <GeoJSONSource key="me" id="me" data={meData}>
        <Layer id="me-around" type="circle" paint={{ 'circle-radius': walk === undefined ? 34 : 22, 'circle-color': meColor, 'circle-opacity': 0.18 }} />
        <Layer id="me-ring" type="circle" paint={{ 'circle-radius': 11, 'circle-color': colors.white }} />
        <Layer id="me-dot" type="circle" paint={{ 'circle-radius': 8, 'circle-color': meColor }} />
      </GeoJSONSource>
      {named.map((stop) => (
        <Marker key={`${stop.id} name`} id={`${stop.id} name`} lngLat={[stop.lng, stop.lat]} anchor="top" offset={[0, 10]}>
          <AppText variant="smallStrong" color={colors.tealDark} numberOfLines={1} style={styles.stopName}>
            {stop.name}
          </AppText>
        </Marker>
      ))}
      {way ? <Ends middle={middle} way={way} homes={homes} /> : null}
      {homes?.map((home) => (
        <Marker key={`home ${home.id}`} id={`home ${home.id}`} lngLat={[home.lng, home.lat]} anchor="bottom">
          <View style={styles.home} accessible accessibilityLabel={home.label}>
            <View style={[styles.bubble, styles.homeName]}>
              <AppText variant="smallStrong" numberOfLines={1}>
                {home.label}
              </AppText>
            </View>
            <HomePin />
          </View>
        </Marker>
      ))}
      {cars.map((car) => (
        <Marker key={car.id} id={car.id} lngLat={[car.lng, car.lat]} onPress={() => onCar?.(car.id)}>
          <View style={styles.touch} accessible accessibilityRole="button" accessibilityLabel={car.label}>
            {car.main ? <View style={styles.around} /> : null}
            <Car heading={car.heading} large={car.main} />
          </View>
        </Marker>
      ))}
      {cars.map((car) => (car.tag ? <CarTag middle={middle} key={`${car.id} tag`} car={car} tag={car.tag} way={way} homes={homes} /> : null))}
    </Map>
  );
}

/** Whether the line leaves this end upwards: then there is room under it. */
function goesUp(end: Spot, line: Line, last: boolean): boolean {
  const near = line.slice(last ? -Math.ceil(line.length / 5) - 1 : 0, last ? undefined : Math.ceil(line.length / 5) + 1);
  return near.reduce((sum, [, lat]) => sum + lat - end.lat, 0) >= 0;
}

/** Whether the name of the first stop is under it: a block north of it has its pin and its name above. */
const nameBelow = (from: Spot, line: Line, homes?: MapHome[]) => !!homes?.some((home) => home.lat >= from.lat) || goesUp(from, line, false);

/** Both ends with their names, which are written towards the middle of the map and beside the line. */
function Ends({ way: { from, to, line }, homes, middle }: { way: MapWay; homes?: MapHome[]; middle: number }) {
  return (
    <>
      {from ? (
        <Marker key="from" id="from" lngLat={[from.lng, from.lat]}>
          <View style={[styles.touch, from.mark === 'next' ? styles.nextAround : from.mark === 'own' ? styles.ownAround : null]}>
            <View style={[styles.from, from.mark === 'next' && styles.next]}>
              <View style={styles.fromCentre} />
            </View>
          </View>
        </Marker>
      ) : null}
      {to ? (
        <Marker key="to" id="to" lngLat={[to.lng, to.lat]}>
          <View style={styles.to}>
            <View style={styles.toCentre} />
          </View>
        </Marker>
      ) : null}
      {from?.name ? <Bubble key="from-name" id="from-name" end={from} below={nameBelow(from, line, homes)} right={from.lng <= middle} /> : null}
      {to?.name ? <Bubble key="to-name" id="to-name" end={to} below={goesUp(to, line, true)} right={to.lng < middle} dark /> : null}
    </>
  );
}

/** Beside the car, towards the middle, and not on the side where the name of the stop is. */
function CarTag({ car, tag, way, homes, middle }: { car: MapCar; tag: string; way?: MapWay; homes?: MapHome[]; middle: number }) {
  const left = car.lng > middle;
  const below = !!way?.from?.name && !nameBelow(way.from, way.line, homes);
  return (
    <Marker id={`${car.id} tag`} lngLat={[car.lng, car.lat]} anchor={`${below ? 'top' : 'bottom'}-${left ? 'right' : 'left'}`} offset={[left ? 24 : -24, below ? 24 : -24]}>
      <View style={[styles.bubble, styles.bubbleDark, styles.tag]}>
        <AppText variant="smallStrong" color={colors.white} numberOfLines={1}>
          {tag}
        </AppText>
      </View>
    </Marker>
  );
}

function Bubble({ id, end, below, right, dark }: { id: string; end: MapEnd; below: boolean; right: boolean; dark?: boolean }) {
  return (
    <Marker id={id} lngLat={[end.lng, end.lat]} anchor={`${below ? 'top' : 'bottom'}-${right ? 'left' : 'right'}`} offset={[right ? -14 : 14, below ? 16 : -16]}>
      <View style={[styles.bubble, dark && styles.bubbleDark]} accessible accessibilityLabel={[end.detail, end.name].filter(Boolean).join('. ')}>
        <AppText variant="smallStrong" color={dark ? colors.white : colors.dark} numberOfLines={1}>
          {end.name}
        </AppText>
        {end.detail ? (
          <AppText variant="micro" color={dark ? colors.dots : colors.gray} numberOfLines={1} style={styles.detail}>
            {end.detail}
          </AppText>
        ) : null}
      </View>
    </Marker>
  );
}

/** Its foot is the place. */
export function HomePin({ off }: { off?: boolean }) {
  return (
    <View style={styles.pin}>
      <View style={[styles.pinHead, off && styles.pinOff]}>
        <Icon name="home" size={18} color={colors.white} />
      </View>
      <View style={[styles.pinStem, off && styles.pinOff]} />
    </View>
  );
}

/** Seen from above, facing north before it is turned. */
function Car({ heading, large }: { heading: number | null; large?: boolean }) {
  return (
    <View style={[styles.car, { transform: [{ rotate: `${heading ?? 0}deg` }, { scale: large ? 1.25 : 1 }] }]}>
      <View style={styles.windscreen} />
      <View style={styles.rearWindow} />
    </View>
  );
}

const styles = StyleSheet.create({
  from: { width: 22, height: 22, borderRadius: 11, borderWidth: 2, borderColor: colors.white, backgroundColor: colors.teal, alignItems: 'center', justifyContent: 'center' },
  fromCentre: { width: 7, height: 7, borderRadius: 4, backgroundColor: colors.white },
  to: { width: 22, height: 22, borderRadius: 6, borderWidth: 2, borderColor: colors.white, backgroundColor: colors.amber, alignItems: 'center', justifyContent: 'center' },
  toCentre: { width: 7, height: 7, borderRadius: 1.5, backgroundColor: colors.white },
  bubble: { maxWidth: 170, gap: 1, paddingHorizontal: 10, paddingVertical: spacing.xs + spacing.xxs, borderRadius: 10, backgroundColor: colors.white, ...shadow.float },
  bubbleDark: { backgroundColor: colors.dark },
  // Seats and minutes in one line, which is long in Amharic.
  tag: { maxWidth: 250 },
  detail: { fontSize: 10, lineHeight: 13, fontWeight: '400' },
  home: { alignItems: 'center', gap: spacing.xxs },
  homeName: { maxWidth: 150 },
  pin: { alignItems: 'center' },
  pinHead: { width: 38, height: 38, borderRadius: 19, borderWidth: 2.5, borderColor: colors.white, backgroundColor: colors.teal, alignItems: 'center', justifyContent: 'center', ...shadow.float },
  pinStem: { width: 3, height: 12, borderBottomLeftRadius: 2, borderBottomRightRadius: 2, backgroundColor: colors.dark },
  pinOff: { backgroundColor: colors.gray },
  stopName: { maxWidth: 120, fontSize: 11, lineHeight: 15 },
  touch: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center' },
  around: { position: 'absolute', width: 52, height: 52, borderRadius: 26, backgroundColor: colors.teal, opacity: 0.18 },
  ownAround: { borderRadius: 22, backgroundColor: mapColors.ownAround },
  nextAround: { borderRadius: 22, backgroundColor: mapColors.nextAround },
  next: { backgroundColor: colors.amber },
  car: { width: 14, height: 24, borderRadius: 4, borderWidth: 1, borderColor: colors.white, backgroundColor: colors.dark, alignItems: 'center' },
  windscreen: { position: 'absolute', top: 4, width: 9, height: 5, borderRadius: 1.5, backgroundColor: mapColors.glass },
  rearWindow: { position: 'absolute', bottom: 3, width: 9, height: 3, borderRadius: 1, backgroundColor: mapColors.glass },
});
