/** P06b Where the passenger's block is (Figma 135:2), P06c too far from the stop (135:267). Mount it to open it. */
import { useRef, useState } from 'react';
import { Keyboard, KeyboardAvoidingView, Modal, Platform, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import type { BlockPickup, BlockPickupOffer, SectionEnd } from '@/api/booking-types';
import { TextField } from '@/components/driver/parts';
import { CityMap, HomePin, type CityMapRef } from '@/components/map/city-map';
import { MapSource } from '@/components/map/map-source';
import { AppText, Button } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { boxAround, circle, distanceM, spotsOf, type Spot } from '@/map/geo';
import { atBlock, BLOCK_LENGTH, tooFar } from '@/riding/block';
import { colors, radius, shadow, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

import { MapButton } from './home-parts';

const EDGE = spacing.xxl;

export function BlockPicker({ stop, offer, chosen, me, onSelect, onClose }: {
  stop: SectionEnd;
  offer: BlockPickupOffer;
  chosen: BlockPickup | null;
  me: Spot | null;
  onSelect: (block: BlockPickup) => void;
  onClose: () => void;
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const insets = useSafeAreaInsets();
  const map = useRef<CityMapRef>(null);
  // Only what is at hand when it opens: later the map is where the person put it.
  const [start] = useState<Spot | null>(() => chosen?.location ?? (me && !tooFar(me, stop.location, offer) ? me : null));
  const [pin, setPin] = useState<Spot>(start ?? stop.location);
  const [placed, setPlaced] = useState(start !== null);
  const [label, setLabel] = useState(chosen?.label ?? '');
  const [height, setHeight] = useState(0);
  const [reach] = useState(() => ({ ...stop.location, metres: offer.maxDistanceMetres }));
  const [around] = useState(() => boxAround(spotsOf(circle(stop.location, offer.maxDistanceMetres))));
  const [view] = useState(() => {
    // The pin is in the middle, so the map begins around the place it means; without one, all that is in reach.
    if (!start) return around;
    const [lat, lng] = [Math.abs(start.lat - stop.location.lat) + 0.0015, Math.abs(start.lng - stop.location.lng) + 0.0015];
    return boxAround([{ lat: start.lat - lat, lng: start.lng - lng }, { lat: start.lat + lat, lng: start.lng + lng }]);
  });

  const name = nameOf(stop, language);
  const far = tooFar(pin, stop.location, offer);
  // Never less than it is, so that it does not say "500 m away, up to 500 m".
  const metres = Math.floor(distanceM(pin, stop.location) / 10) * 10 + 10;
  const text = label.trim();

  // On a slow phone the map can be ahead of what it has told: the place is where the pin is seen now.
  const choose = async () => {
    const seen = (await map.current?.middle()) ?? pin;
    if (tooFar(seen, stop.location, offer)) setPin(seen);
    else onSelect({ label: text, location: seen });
  };

  return (
    <Modal animationType="slide" onRequestClose={onClose}>
      <KeyboardAvoidingView style={styles.screen} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <View style={styles.map} onLayout={({ nativeEvent }) => setHeight(nativeEvent.layout.height)}>
          {height > 0 ? (
            <CityMap
              ref={map}
              height={height}
              start={view}
              // The same on both sides: the middle of the map is under the pin.
              covered={{ top: EDGE, bottom: EDGE, left: EDGE, right: EDGE }}
              stops={[]}
              cars={[]}
              way={{ line: [], from: { ...stop.location, name, detail: interpolate(m.riding.blockStop, { time: formatTime(stop.at, i18n) }) } }}
              reach={reach}
              streets
              onMoved={Keyboard.dismiss}
              onMiddle={(middle, moved) => {
                if (!moved) return;
                setPin(middle);
                setPlaced(true);
              }}
            />
          ) : null}
          <View style={styles.middle} pointerEvents="none">
            {/* Its foot is in the middle. */}
            <View style={styles.foot}>
              <HomePin off={far} />
            </View>
          </View>
          <MapSource map={map} streets style={styles.source} />
          <View style={[styles.back, { top: insets.top + spacing.xs }]} pointerEvents="box-none">
            <MapButton icon="back" label={m.drive.back} onPress={onClose} />
            {far ? (
              <MapButton
                icon="locate"
                label={m.riding.blockBack}
                tone={colors.teal}
                onPress={() => {
                  map.current?.show(around);
                  setPin(stop.location);
                  setPlaced(false);
                }}
              />
            ) : null}
          </View>
        </View>
        <View style={[styles.panel, { paddingBottom: insets.bottom + spacing.sm }]}>
          <View>
            <AppText variant="title" accessibilityRole="header">
              {m.riding.blockTitle}
            </AppText>
            <AppText variant="small" color={colors.gray}>
              {m.riding.blockMove}
            </AppText>
          </View>
          <TextField label={m.riding.blockField} help={m.riding.blockHelp} placeholder={m.riding.blockExample} value={label} onChangeText={setLabel} maxLength={BLOCK_LENGTH} autoCorrect={false} returnKeyType="done" />
          <View style={[styles.line, far && styles.lineFar]} accessible accessibilityLiveRegion="polite">
            <AppText variant="captionStrong" color={far ? colors.danger : colors.dark} style={styles.flex}>
              {far
                ? interpolate(m.riding.blockFar, { metres, stop: name, most: offer.maxDistanceMetres })
                : interpolate(m.riding.blockThere, { time: formatTime(atBlock(stop.at, offer), i18n) })}
            </AppText>
            {far ? null : (
              <AppText variant="captionStrong" color={colors.teal}>
                {`+${formatMoney(offer.surcharge, language)}`}
              </AppText>
            )}
          </View>
          <Button variant="secondary" label={m.riding.blockHere} disabled={!placed || far || text.length === 0} onPress={() => void choose()} />
        </View>
      </KeyboardAvoidingView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.white },
  flex: { flex: 1 },
  map: { flex: 1, overflow: 'hidden', backgroundColor: colors.bg },
  middle: { ...StyleSheet.absoluteFill, alignItems: 'center' },
  foot: { height: '50%', justifyContent: 'flex-end' },
  source: { position: 'absolute', left: spacing.xl, bottom: radius.xl + spacing.sm },
  back: { position: 'absolute', left: spacing.xl, right: spacing.xl, flexDirection: 'row', justifyContent: 'space-between' },
  // Over the edge of the map, whose middle stays under the pin.
  panel: { gap: spacing.lg, marginTop: -radius.xl, borderTopLeftRadius: radius.xl, borderTopRightRadius: radius.xl, paddingTop: spacing.xl, paddingHorizontal: spacing.xl, backgroundColor: colors.white, ...shadow.sheet },
  // Room for two lines, so that the map does not move when it is too far.
  line: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 62, padding: 14, borderRadius: radius.md, backgroundColor: colors.tealBg },
  lineFar: { backgroundColor: colors.dangerLight },
});
