/**
 * The frame of every screen about one ride (Figma P06, P09, P10, P12, D05, D06): the map, what floats on it, a sheet
 * and, under everything, what to do. The map follows what `focus` says until the person moves it; then a button goes back.
 */
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { useLeave } from '@/components/driver/step-screen';
import { MapButton } from '@/components/riding/home-parts';
import { AppText, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import type { Box, Line, Spot } from '@/map/geo';
import type { TripPicture } from '@/map/trip';
import { colors, radius, shadow, spacing } from '@/theme/tokens';
import { useInFront } from '@/trips/hooks';

import { CityMap, type CityMapRef, type MapCar, type MapEnd, type MapHome, type MapStop, type MapWay } from './city-map';
import { MapSheet } from './map-sheet';

/** Room for a name under a stop, above the sheet. */
const LABEL = 60;

export interface MapPicture {
  /** What has to be seen. The map moves only when `focus` changes. */
  box: Box;
  focus: string;
  way?: MapWay;
  stops: MapStop[];
  cars: MapCar[];
  me?: Spot | null;
  walk?: Line | null;
  homes?: MapHome[];
}

/** The marks of one ride. `car`: said and written beside the vehicle. */
export function pictureOf(trip: TripPicture, { from, to, car }: { from?: Omit<MapEnd, keyof Spot>; to?: Omit<MapEnd, keyof Spot>; car?: Pick<MapCar, 'label' | 'tag'> }): MapPicture {
  return {
    box: trip.box,
    focus: trip.focus,
    way: { line: trip.line, behind: trip.behind, from: trip.from ? { ...trip.from, ...from } : undefined, to: { ...trip.to, ...to } },
    stops: trip.stops.map((stop) => ({ name: '', ...stop })),
    cars: trip.vehicle ? [{ id: 'car', ...trip.vehicle.at, heading: trip.vehicle.heading, main: true, label: car?.label ?? '', tag: car?.tag }] : [],
    me: trip.me,
    walk: trip.walk,
    homes: trip.homes,
  };
}

/** Over the map, across the whole width: what is going on right now (Figma 18:438, 24:132). */
export function MapBanner({ title, detail, figure, caption, dark }: { title: string; detail?: string; figure?: string; caption?: string; dark?: boolean }) {
  const { m } = useI18n();
  const leave = useLeave();
  return (
    <View style={[styles.banner, dark && styles.bannerDark]}>
      <Pressable accessibilityRole="button" accessibilityLabel={m.drive.back} hitSlop={12} onPress={leave} style={({ pressed }) => pressed && styles.pressed}>
        <Icon name="back" size={24} color={colors.onTeal} />
      </Pressable>
      <View style={styles.bannerText} accessible accessibilityLiveRegion="polite">
        <AppText variant="bodyStrong" color={colors.onTeal}>
          {title}
        </AppText>
        {detail ? (
          <AppText variant="small" color={colors.tealLight}>
            {detail}
          </AppText>
        ) : null}
      </View>
      {figure ? (
        <View style={styles.bannerFigure} accessible>
          <AppText variant="field" color={colors.onTeal} style={styles.bold}>
            {figure}
          </AppText>
          {caption ? (
            <AppText variant="micro" color={colors.tealLight} style={styles.regular}>
              {caption}
            </AppText>
          ) : null}
        </View>
      ) : null}
    </View>
  );
}

export function MapScreen({ picture, sheetTop, banner, right, buttons, footer, gray, typed, children }: {
  picture: MapPicture;
  /** Where the sheet begins, as a part of the screen. */
  sheetTop: number;
  /** Over the whole width, instead of the back button. */
  banner?: ReactNode;
  /** Opposite the back button. */
  right?: ReactNode;
  /** On the map, above the sheet. */
  buttons?: ReactNode;
  footer?: ReactNode;
  /** The sheet holds white cards. */
  gray?: boolean;
  /** The sheet has a field to type in. */
  typed?: boolean;
  children: ReactNode;
}) {
  const { m } = useI18n();
  const insets = useSafeAreaInsets();
  const leave = useLeave();
  // Behind another screen the map has no size to fit anything into.
  const inFront = useInFront();
  const map = useRef<CityMapRef>(null);
  const [height, setHeight] = useState(0);
  const [head, setHead] = useState(44);
  const [foot, setFoot] = useState(0);
  const [begins, setBegins] = useState<number | null>(null);
  const [moved, setMoved] = useState(false);
  const top = Math.round(height * sheetTop);
  const above = insets.top + spacing.xs + head + spacing.xxxl;
  // A sheet that is almost as high as the screen leaves no room for names, and the map needs some.
  const covered = { top: Math.min(above, height / 2), bottom: Math.min(height - (begins ?? top) + LABEL, height - Math.min(above, height / 2) - LABEL), left: spacing.xxxl + spacing.md, right: spacing.xxxl + spacing.md };

  // Not at the very first: that is where the map starts.
  const view = begins === null ? null : `${picture.focus} ${begins}`;
  const shown = useRef<string | null>(null);
  useEffect(() => {
    if (view === null || shown.current === view || moved || !inFront) return;
    shown.current = view;
    map.current?.show(picture.box);
  }, [view, moved, inFront, picture.box]);

  return (
    <View style={styles.screen} onLayout={({ nativeEvent }) => setHeight(nativeEvent.layout.height)}>
      {height > 0 ? (
        <>
          <CityMap ref={map} height={height} start={picture.box} covered={covered} stops={picture.stops} way={picture.way} cars={picture.cars} me={picture.me} walk={picture.walk} homes={picture.homes} onMoved={() => setMoved(true)} />
          <View style={[styles.head, { top: insets.top + spacing.xs }]} pointerEvents="box-none" onLayout={({ nativeEvent }) => setHead(nativeEvent.layout.height)}>
            {banner ?? (
              <View style={styles.row} pointerEvents="box-none">
                <MapButton icon="back" label={m.drive.back} onPress={leave} />
                {right}
              </View>
            )}
          </View>
          <MapSheet
            height={height}
            top={top}
            // The last one is still known when a screen has none any more.
            foot={footer ? foot : insets.bottom - spacing.lg}
            fit
            gray={gray}
            typed={typed}
            onTop={setBegins}
            above={
              <View style={styles.above} pointerEvents="box-none">
                <Pressable accessibilityRole="button" accessibilityLabel={m.home.mapSource} accessibilityHint={m.home.mapSourceHint} hitSlop={12} onPress={() => map.current?.about()}>
                  <AppText variant="micro" color={colors.gray}>
                    {m.home.mapSource}
                  </AppText>
                </Pressable>
                <View style={styles.buttons} pointerEvents="box-none">
                  {moved ? (
                    <MapButton
                      icon="locate"
                      label={m.follow.mapBack}
                      tone={colors.teal}
                      onPress={() => {
                        shown.current = null;
                        setMoved(false);
                      }}
                    />
                  ) : null}
                  {buttons}
                </View>
              </View>
            }>
            <View style={styles.content}>{children}</View>
          </MapSheet>
          {footer ? (
            <View style={[styles.foot, { paddingBottom: insets.bottom + spacing.sm }]} onLayout={({ nativeEvent }) => setFoot(nativeEvent.layout.height)}>
              {footer}
            </View>
          ) : null}
        </>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.bg },
  head: { position: 'absolute', left: spacing.xl, right: spacing.xl },
  row: { flexDirection: 'row', justifyContent: 'space-between' },
  bold: { fontWeight: '700' },
  regular: { fontWeight: '400' },
  pressed: { opacity: 0.7 },
  banner: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 60, paddingHorizontal: spacing.lg, paddingVertical: spacing.md, borderRadius: radius.lg, backgroundColor: colors.teal, ...shadow.float },
  bannerDark: { backgroundColor: colors.tealDark },
  bannerText: { flex: 1, gap: 2 },
  bannerFigure: { alignItems: 'flex-end' },
  above: { flexDirection: 'row', alignItems: 'flex-end', justifyContent: 'space-between', paddingHorizontal: spacing.xl },
  buttons: { gap: spacing.sm },
  content: { paddingHorizontal: spacing.xl, gap: spacing.lg },
  foot: { position: 'absolute', left: 0, right: 0, bottom: 0, gap: spacing.sm, paddingHorizontal: spacing.xl, paddingTop: 14, backgroundColor: colors.white, ...shadow.sheet },
});
