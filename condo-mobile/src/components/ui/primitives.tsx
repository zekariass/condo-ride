/**
 * Small building blocks from the Figma screens: cards, pills, chips, avatars, seat indicators, plates and the
 * stop-to-stop route line. Each is used by at least one designed screen (P03–P13, D02–D07).
 */
import type { ReactNode } from 'react';
import { Pressable, StyleSheet, View, type ViewStyle } from 'react-native';

import { colors, radius, shadow, spacing, touchTarget } from '@/theme/tokens';

import { Icon, type IconName } from './icon';
import { AppText } from './text';

export function Card({ children, style }: { children: ReactNode; style?: ViewStyle }) {
  return <View style={[styles.card, style]}>{children}</View>;
}

type PillTone = 'teal' | 'amber' | 'gray' | 'success' | 'danger';

const PILL: Record<PillTone, { bg: string; fg: string }> = {
  teal: { bg: colors.tealBg, fg: colors.tealDark },
  amber: { bg: colors.amberLight, fg: colors.amberDark },
  gray: { bg: colors.bg, fg: colors.gray },
  success: { bg: colors.successLight, fg: colors.success },
  danger: { bg: colors.dangerLight, fg: colors.danger },
};

/** Status pill, for example "Departs in 25 min" or "Peak hours · 7:00–9:00". */
export function StatusPill({ label, tone = 'teal', icon }: { label: string; tone?: PillTone; icon?: IconName }) {
  const t = PILL[tone];
  return (
    <View style={[styles.pill, { backgroundColor: t.bg }]}>
      {icon ? <Icon name={icon} size={14} color={t.fg} /> : null}
      <AppText variant="captionStrong" color={t.fg}>
        {label}
      </AppText>
    </View>
  );
}

/** Selectable chip used for segmented choices (language, clock, calendar, filters). */
export function Chip({ label, selected, onPress }: { label: string; selected: boolean; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="radio"
      accessibilityState={{ selected }}
      onPress={onPress}
      style={[styles.chip, selected ? styles.chipSelected : styles.chipIdle]}>
      <AppText variant="captionStrong" color={selected ? colors.onTeal : colors.dark}>
        {label}
      </AppText>
    </Pressable>
  );
}

/** Initials avatar (driver photos come later from verified profile pictures). */
export function Avatar({ name, size = 40 }: { name: string; size?: number }) {
  const initials = name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0]?.toUpperCase())
    .join('');
  return (
    <View style={[styles.avatar, { width: size, height: size, borderRadius: size / 2 }]}>
      <AppText variant="captionStrong" color={colors.onTeal}>
        {initials}
      </AppText>
    </View>
  );
}

/** Seats left as blocks: filled = booked, outlined = free. "2 of 4 left". */
export function SeatIndicator({ total, booked }: { total: number; booked: number }) {
  return (
    <View style={styles.seats} accessibilityLabel={`${total - booked} of ${total} seats left`}>
      {Array.from({ length: total }, (_, i) => (
        <View key={i} style={[styles.seat, i < booked ? styles.seatBooked : styles.seatFree]} />
      ))}
    </View>
  );
}

/** Licence plate, for example "3 A 12345". Full plates are shown only after booking (API specification §5). */
export function Plate({ text }: { text: string }) {
  return (
    <View style={styles.plate}>
      <AppText variant="captionStrong">{text}</AppText>
    </View>
  );
}

/** Pickup → drop-off line: teal ring at the start, amber square at the end, dotted connector. */
export function RouteLine({ from, to, duration }: { from: string; to: string; duration?: string }) {
  return (
    <View style={styles.routeRow}>
      <View style={styles.routeRail}>
        <View style={styles.routeStart} />
        <View style={styles.routeDots} />
        <View style={styles.routeEnd} />
      </View>
      <View style={styles.routeStops}>
        <AppText variant="bodyStrong">{from}</AppText>
        <AppText variant="bodyStrong">{to}</AppText>
      </View>
      {duration ? (
        <AppText variant="caption" color={colors.gray}>
          {duration}
        </AppText>
      ) : null}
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
  card: {
    backgroundColor: colors.white,
    borderRadius: radius.lg,
    borderWidth: 1,
    borderColor: colors.line,
    padding: spacing.lg,
    ...shadow.card,
  },
  pill: {
    flexDirection: 'row',
    alignItems: 'center',
    alignSelf: 'flex-start',
    gap: spacing.xs,
    paddingHorizontal: spacing.sm,
    paddingVertical: spacing.xxs + 1,
    borderRadius: radius.sm,
  },
  chip: {
    minHeight: touchTarget - 8,
    paddingHorizontal: spacing.lg,
    borderRadius: radius.pill,
    alignItems: 'center',
    justifyContent: 'center',
    borderWidth: 1,
  },
  chipSelected: { backgroundColor: colors.teal, borderColor: colors.teal },
  chipIdle: { backgroundColor: colors.white, borderColor: colors.line },
  avatar: { backgroundColor: colors.amberDark, alignItems: 'center', justifyContent: 'center' },
  seats: { flexDirection: 'row', gap: 3 },
  seat: { width: 12, height: 16, borderRadius: 3 },
  seatBooked: { backgroundColor: colors.line },
  seatFree: { backgroundColor: colors.teal },
  plate: {
    borderWidth: 1.5,
    borderColor: colors.dark,
    borderRadius: 4,
    paddingHorizontal: spacing.sm,
    paddingVertical: 1,
    alignSelf: 'flex-start',
  },
  routeRow: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  routeRail: { alignItems: 'center', width: 12, paddingVertical: 6 },
  routeStart: { width: 12, height: 12, borderRadius: 6, borderWidth: 3, borderColor: colors.teal },
  routeDots: { width: 0, height: 14, borderLeftWidth: 2, borderColor: colors.gray, borderStyle: 'dotted', marginVertical: 2 },
  routeEnd: { width: 11, height: 11, borderRadius: 2, backgroundColor: colors.amber },
  routeStops: { flex: 1, gap: spacing.md },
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
