/**
 * Small building blocks from the Figma screens: cards, pills, chips, avatars, seat indicators, plates and the
 * stop-to-stop route line. Each is used by at least one designed screen (P03–P13, D02–D07).
 */
import { useEffect, useState, type ReactNode } from 'react';
import { Pressable, StyleSheet, View, type ViewStyle } from 'react-native';
import { Image, type ImageSource } from 'expo-image';

import { driverPhoto } from '@/api/driver-photos';
import { avatarColors, colors, plateBlue, radius, shadow, spacing, touchTarget } from '@/theme/tokens';

import { Icon, type IconName } from './icon';
import { AppText } from './text';

/** `outlined`: on a white sheet, where white alone cannot be seen. */
export function Card({ children, outlined, style }: { children: ReactNode; outlined?: boolean; style?: ViewStyle }) {
  return <View style={[styles.card, outlined && styles.outlined, style]}>{children}</View>;
}

/** Seats of a car. */
const MAX_BLOCKS = 7;

type PillTone = 'teal' | 'amber' | 'gray' | 'success' | 'danger';

const PILL: Record<PillTone, { bg: string; fg: string }> = {
  teal: { bg: colors.tealBg, fg: colors.tealDark },
  amber: { bg: colors.amberLight, fg: colors.amberDark },
  gray: { bg: colors.bg, fg: colors.gray },
  success: { bg: colors.successLight, fg: colors.success },
  danger: { bg: colors.dangerLight, fg: colors.danger },
};

/** Status pill, for example "Departs in 25 min" or "Peak hours · 7:00–9:00". */
export function StatusPill({ label, tone = 'teal', icon, dot }: { label: string; tone?: PillTone; icon?: IconName; dot?: boolean }) {
  const t = PILL[tone];
  return (
    <View style={[styles.pill, { backgroundColor: t.bg }]}>
      {dot ? <View style={[styles.pillDot, { backgroundColor: t.fg }]} /> : null}
      {icon ? <Icon name={icon} size={12} color={t.fg} /> : null}
      <AppText variant="microStrong" color={t.fg} style={styles.shrink}>
        {label}
      </AppText>
    </View>
  );
}

/** Selectable chip used for segmented choices (language, clock, calendar, filters). */
export function Chip({ label, selected, icon, onPress }: { label: string; selected: boolean; icon?: IconName; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="radio"
      accessibilityState={{ selected }}
      onPress={onPress}
      style={[styles.chip, selected ? styles.chipSelected : styles.chipIdle]}>
      {icon ? <Icon name={icon} size={14} color={selected ? colors.onTeal : colors.dark} /> : null}
      <AppText variant="captionStrong" color={selected ? colors.onTeal : colors.dark}>
        {label}
      </AppText>
    </Pressable>
  );
}

/** Two or three views of one screen, side by side. */
export function Segments<T extends string>({ value, options, onChange }: { value: T; options: { value: T; label: string }[]; onChange: (value: T) => void }) {
  return (
    <View style={styles.segments} accessibilityRole="tablist">
      {options.map((option) => {
        const on = option.value === value;
        return (
          <Pressable key={option.value} accessibilityRole="tab" accessibilityState={{ selected: on }} hitSlop={{ top: 4, bottom: 4 }} onPress={() => onChange(option.value)} style={[styles.segment, on && styles.segmentOn]}>
            <AppText variant={on ? 'labelStrong' : 'label'} color={on ? colors.dark : colors.gray} align="center">
              {option.label}
            </AppText>
          </Pressable>
        );
      })}
    </View>
  );
}

/** One of several, or not. The row around it is what is pressed and read out. */
export function Radio({ on }: { on: boolean }) {
  return <View style={[styles.radio, on && styles.radioOn]}>{on ? <View style={styles.radioDot} /> : null}</View>;
}

/** Initials avatar (driver photos come later from verified profile pictures). */
/** The first letters of the name, and over them the photo of a driver who has one, as soon as it is there. */
export function Avatar({ name, photoId, size = 40 }: { name: string; photoId?: string | null; size?: number }) {
  const initials = name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0]?.toUpperCase())
    .join('');
  return (
    <View style={[styles.avatar, { width: size, height: size, borderRadius: size / 2, backgroundColor: avatarColors[[...name].reduce((sum, letter) => sum + letter.charCodeAt(0), 0) % avatarColors.length] }]}>
      <AppText variant="captionStrong" color={colors.onTeal} style={{ fontSize: size * 0.36, lineHeight: size * 0.46 }}>
        {initials}
      </AppText>
      {photoId ? <DriverPhoto key={photoId} photoId={photoId} /> : null}
    </View>
  );
}

/** Draws nothing until it is loaded, or when it cannot be. */
function DriverPhoto({ photoId }: { photoId: string }) {
  const [source, setSource] = useState<ImageSource | null>(null);
  useEffect(() => {
    let shown = true;
    void driverPhoto(photoId).then((found) => shown && setSource(found));
    return () => {
      shown = false;
    };
  }, [photoId]);
  return source ? <Image source={source} style={StyleSheet.absoluteFill} contentFit="cover" cachePolicy="memory-disk" accessible={false} /> : null;
}

/** Seats as blocks, the free ones in teal; `label` says it in words, "2 of 4 left". A minibus has too many to draw. */
export function SeatIndicator({ total, free, label }: { total: number; free: number; /** Without words, for beside them. */ label?: string }) {
  return (
    <View style={styles.seatInfo} accessible={!!label} accessibilityLabel={label}>
      {total <= MAX_BLOCKS ? (
        <View style={styles.seats}>
          {Array.from({ length: total }, (_, i) => (
            <View key={i} style={[styles.seat, i >= total - free && styles.seatFree]} />
          ))}
        </View>
      ) : null}
      {label ? (
        <AppText variant="microStrong" color={colors.teal} align="right">
          {label}
        </AppText>
      ) : null}
    </View>
  );
}

/** Licence plate, for example "3 AA B45123": the code on blue, then the rest. Full plates are shown only after booking (API specification §5). */
export function Plate({ text }: { text: string }) {
  const [, code, rest] = /^(\d+)[ -](.+)$/.exec(text) ?? [null, null, text];
  return (
    <View style={styles.plate} accessible accessibilityLabel={text}>
      {code ? (
        <View style={styles.plateCode}>
          <AppText variant="microStrong" color={colors.white} style={styles.plateDigit}>
            {code}
          </AppText>
        </View>
      ) : null}
      <AppText variant="smallStrong" style={styles.plateText}>
        {rest}
      </AppText>
    </View>
  );
}

/** Pickup → drop-off line: teal ring at the start, amber square at the end, dotted connector. `times`: larger, with when. */
export function RouteLine({ from, to, times, duration, aside }: { from: string; to: string; times?: [string, string]; duration?: string; aside?: ReactNode }) {
  return (
    <View style={styles.routeRow}>
      <View style={styles.routeRail}>
        <View style={styles.routeStart} />
        <View style={[styles.routeDots, times && styles.routeDotsLarge]}>
          {[0, 1, 2, 3].map((dot) => (
            <View key={dot} style={styles.routeDot} />
          ))}
        </View>
        <View style={styles.routeEnd} />
      </View>
      <View style={styles.routeStops}>
        {[from, to].map((name, i) => (
          <View key={i} style={styles.routeStop} accessible={!!times}>
            <AppText variant={times ? 'bodyStrong' : 'label'} numberOfLines={1} style={styles.flex}>
              {name}
            </AppText>
            {times ? (
              <AppText variant="label" color={colors.gray}>
                {times[i]}
              </AppText>
            ) : null}
          </View>
        ))}
      </View>
      {duration ? (
        <AppText variant="small" color={colors.gray}>
          {duration}
        </AppText>
      ) : null}
      {aside}
    </View>
  );
}

/** A tappable settings or menu row. */
export function ListRow({ icon, label, value, tone, onPress }: { icon?: IconName; label: string; value?: string; tone?: 'danger'; onPress?: () => void }) {
  return (
    <Pressable accessibilityRole={onPress ? 'button' : undefined} onPress={onPress} style={styles.listRow}>
      {icon ? <Icon name={icon} color={tone ? colors.danger : colors.teal} /> : null}
      <AppText variant="body" color={tone ? colors.danger : undefined} style={styles.flex}>
        {label}
      </AppText>
      {value ? (
        <AppText variant="caption" color={colors.gray}>
          {value}
        </AppText>
      ) : null}
      {onPress ? <Icon name="chevronRight" size={16} color={colors.gray} /> : null}
    </Pressable>
  );
}

export function EmptyState({ icon, title, body }: { icon: IconName; title: string; body: string }) {
  return (
    <View style={styles.empty}>
      <View style={styles.emptyIcon}>
        <Icon name={icon} size={28} color={colors.teal} />
      </View>
      <AppText variant="heading" align="center">
        {title}
      </AppText>
      <AppText variant="body" color={colors.gray} align="center">
        {body}
      </AppText>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shrink: { flexShrink: 1 },
  card: {
    backgroundColor: colors.white,
    borderRadius: radius.lg,
    padding: spacing.lg,
  },
  outlined: { borderWidth: 1, borderColor: colors.line },
  pill: {
    flexDirection: 'row',
    alignItems: 'center',
    alignSelf: 'flex-start',
    gap: spacing.xs,
    paddingHorizontal: spacing.sm,
    paddingVertical: spacing.xs,
    borderRadius: radius.sm,
  },
  pillDot: { width: 5, height: 5, borderRadius: 3 },
  chip: {
    minHeight: touchTarget - 8,
    paddingHorizontal: spacing.lg,
    borderRadius: radius.pill,
    flexDirection: 'row',
    gap: 6,
    alignItems: 'center',
    justifyContent: 'center',
    borderWidth: 1,
  },
  chipSelected: { backgroundColor: colors.teal, borderColor: colors.teal },
  chipIdle: { backgroundColor: colors.white, borderColor: colors.line },
  segments: { flexDirection: 'row', padding: 4, borderRadius: radius.md, backgroundColor: colors.line },
  segment: { flex: 1, minHeight: 36, alignItems: 'center', justifyContent: 'center', borderRadius: 9, paddingHorizontal: spacing.sm },
  segmentOn: { backgroundColor: colors.white, ...shadow.card, shadowOpacity: 0.1, shadowRadius: 3, shadowOffset: { width: 0, height: 1 } },
  radio: { width: 22, height: 22, borderRadius: 11, borderWidth: 2, borderColor: colors.handle, alignItems: 'center', justifyContent: 'center' },
  radioOn: { borderColor: colors.teal },
  radioDot: { width: 12, height: 12, borderRadius: 6, backgroundColor: colors.teal },
  avatar: { alignItems: 'center', justifyContent: 'center', overflow: 'hidden' },
  seatInfo: { alignItems: 'flex-end', gap: spacing.xs + 1 },
  seats: { flexDirection: 'row', gap: 3 },
  seat: { width: 10, height: 13, borderRadius: 3, backgroundColor: colors.line },
  seatFree: { backgroundColor: colors.teal },
  plate: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.xs + 1,
    borderWidth: 1.5,
    borderColor: colors.dark,
    borderRadius: 5,
    paddingHorizontal: 6,
    paddingVertical: 3,
    alignSelf: 'flex-start',
    backgroundColor: colors.white,
  },
  plateCode: { minWidth: 15, height: 15, borderRadius: 2, alignItems: 'center', justifyContent: 'center', backgroundColor: plateBlue },
  plateDigit: { fontSize: 10, lineHeight: 13 },
  plateText: { fontWeight: '700', letterSpacing: 0.2 },
  routeRow: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  routeRail: { alignItems: 'center', width: 12 },
  routeStart: { width: 12, height: 12, borderRadius: 6, borderWidth: 3, borderColor: colors.teal, backgroundColor: colors.white },
  // A dotted border on one side only is drawn as a line on iOS.
  routeDots: { height: 14, justifyContent: 'space-between', marginVertical: 2 },
  routeDot: { width: 2, height: 2, borderRadius: 1, backgroundColor: colors.dots },
  routeDotsLarge: { height: 16 },
  routeStop: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  routeEnd: { width: 10, height: 10, borderRadius: 2, backgroundColor: colors.amber },
  routeStops: { flex: 1, gap: 9 },
  listRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.md,
    minHeight: touchTarget + 4,
    paddingHorizontal: spacing.lg,
    borderBottomWidth: StyleSheet.hairlineWidth,
    borderColor: colors.line,
    backgroundColor: colors.white,
  },
  empty: { alignItems: 'center', gap: spacing.sm, paddingHorizontal: spacing.xxl, paddingVertical: spacing.xxxl },
  emptyIcon: {
    width: 56,
    height: 56,
    borderRadius: 28,
    backgroundColor: colors.tealBg,
    alignItems: 'center',
    justifyContent: 'center',
    marginBottom: spacing.sm,
  },
});
