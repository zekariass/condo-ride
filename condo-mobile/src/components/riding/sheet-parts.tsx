/** Pieces on the white sheet of a ride's map (Figma P06, P09, P10, P12). */
import type { ReactNode } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';

import { AppText, Avatar, Icon, Plate, Radio, type IconName } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { carText, ratingText } from '@/riding/texts';
import { colors, radius, spacing } from '@/theme/tokens';

/** What it is about on the left, one figure on the right. */
export function SheetHead({ above, title, below, figure, caption, aside }: { above?: ReactNode; title: string; below?: ReactNode; figure?: string; caption?: string; /** Instead of the figure. */ aside?: ReactNode }) {
  return (
    <View style={styles.head}>
      <View style={styles.headText}>
        {above}
        <AppText variant="title" accessibilityRole="header" accessibilityLiveRegion="polite">
          {title}
        </AppText>
        {typeof below === 'string' ? (
          <AppText variant="caption" color={colors.gray}>
            {below}
          </AppText>
        ) : (
          below
        )}
      </View>
      {aside}
      {figure ? (
        <View style={styles.figure} accessible>
          <AppText variant="title" color={colors.teal}>
            {figure}
          </AppText>
          {caption ? (
            <AppText variant="micro" color={colors.gray} align="right" style={styles.regular}>
              {caption}
            </AppText>
          ) : null}
        </View>
      ) : null}
    </View>
  );
}

/** One of the ways or places to get on. Without `onPress` it is the only one. */
export function StopChoice({ title, detail, note, walk, icon, selected, onPress }: {
  title: string;
  detail: string;
  /** Under the mark on the right. */
  note?: string;
  walk?: string;
  /** In front, with the mark behind; without it the mark is in front. */
  icon?: IconName;
  selected: boolean;
  onPress?: () => void;
}) {
  return (
    <Pressable
      accessibilityRole="radio"
      accessibilityState={{ selected }}
      accessibilityLabel={[title, detail, walk, note].filter(Boolean).join('. ')}
      disabled={!onPress}
      onPress={onPress}
      style={({ pressed }) => [styles.choice, selected && styles.chosen, pressed && styles.pressed]}>
      {icon ? (
        <View style={styles.choiceIcon}>
          <Icon name={icon} size={18} color={colors.teal} />
        </View>
      ) : (
        <Radio on={selected} />
      )}
      <View style={styles.flex}>
        <AppText variant={icon ? 'labelStrong' : 'bodyStrong'}>{title}</AppText>
        <AppText variant="small" color={colors.gray}>
          {detail}
        </AppText>
      </View>
      {walk ? (
        <View style={styles.walk}>
          <Icon name="walk" size={14} color={selected ? colors.teal : colors.gray} />
          <AppText variant="microStrong" color={selected ? colors.teal : colors.gray}>
            {walk}
          </AppText>
        </View>
      ) : null}
      {icon ? (
        <View style={styles.choiceEnd}>
          <Radio on={selected} />
          {note ? (
            <AppText variant="microStrong" color={colors.teal}>
              {note}
            </AppText>
          ) : null}
        </View>
      ) : null}
    </Pressable>
  );
}

type Vehicle = Parameters<typeof carText>[0] & { plate?: string | null };

/** Who comes in what: to find each other at the stop. */
export function DriverRow({ driver, vehicle, detail, aside }: { driver: { firstName: string; photoId?: string | null; rating?: number | null }; vehicle: Vehicle; detail?: string; aside?: ReactNode }) {
  const { language } = useI18n();
  return (
    <View style={styles.driver}>
      <Avatar name={driver.firstName} photoId={driver.photoId} size={vehicle.plate ? 48 : 40} />
      <View style={styles.driverText}>
        <View style={styles.name}>
          <AppText variant="bodyStrong" numberOfLines={1} style={styles.shrink}>
            {driver.firstName}
          </AppText>
          <Stars rating={driver.rating} />
        </View>
        <AppText variant="small" color={colors.gray}>
          {[carText(vehicle, language), detail].filter(Boolean).join(' · ')}
        </AppText>
        {vehicle.plate ? (
          <View style={styles.plate}>
            <Plate text={vehicle.plate} />
          </View>
        ) : null}
      </View>
      {aside}
    </View>
  );
}

/** The driver's average and how many ratings it comes from, "4.8 (23)"; nothing until there are enough. */
export function Stars({ rating, count, small }: { rating?: number | null; count?: number | null; small?: boolean }) {
  const { m } = useI18n();
  if (rating == null) return null;
  return (
    <View style={styles.name} accessible accessibilityLabel={ratingText(rating, count, m)}>
      <Icon name="starFull" size={12} color={colors.amber} />
      <AppText variant={small ? 'smallStrong' : 'captionStrong'}>{rating.toFixed(1)}</AppText>
      {count ? (
        <AppText variant={small ? 'small' : 'caption'} color={colors.gray}>
          {`(${count})`}
        </AppText>
      ) : null}
    </View>
  );
}

/** One of up to three things to do, side by side. */
export function ActionTile({ icon, label, danger, onPress }: { icon: IconName; label: string; danger?: boolean; onPress: () => void }) {
  const color = danger ? colors.danger : colors.dark;
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={label} onPress={onPress} style={({ pressed }) => [styles.tile, danger && styles.tileDanger, pressed && styles.pressed]}>
      <Icon name={icon} size={20} color={color} />
      <AppText variant="smallStrong" color={color} align="center">
        {label}
      </AppText>
    </Pressable>
  );
}

export function Tiles({ children }: { children: ReactNode }) {
  return <View style={styles.tiles}>{children}</View>;
}

/** On amber: what they should know before going on. */
export function Hint({ icon, children }: { icon: IconName; children: string }) {
  return (
    <View style={styles.hint} accessible>
      <Icon name={icon} size={18} color={colors.amberDark} />
      <AppText variant="small" color={colors.amberInk} style={[styles.flex, styles.hintText]}>
        {children}
      </AppText>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shrink: { flexShrink: 1 },
  regular: { fontWeight: '400' },
  hintText: { lineHeight: 17 },
  pressed: { opacity: 0.7 },
  head: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
  headText: { flex: 1, gap: spacing.xs, alignItems: 'flex-start' },
  figure: { alignItems: 'flex-end', maxWidth: '45%' },
  choice: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 62, paddingHorizontal: spacing.lg, paddingVertical: spacing.md, borderRadius: radius.button, borderWidth: 1.5, borderColor: colors.line, backgroundColor: colors.white },
  chosen: { borderColor: colors.teal, backgroundColor: colors.tealBg },
  choiceIcon: { width: 36, height: 36, borderRadius: 18, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.white },
  choiceEnd: { alignItems: 'flex-end', gap: spacing.xs },
  walk: { flexDirection: 'row', alignItems: 'center', gap: spacing.xxs },
  driver: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  driverText: { flex: 1, gap: 3 },
  name: { flexDirection: 'row', alignItems: 'center', gap: spacing.xs + 1 },
  plate: { marginTop: 3 },
  tiles: { flexDirection: 'row', gap: 10 },
  tile: { flex: 1, minHeight: 65, alignItems: 'center', justifyContent: 'center', gap: 6, padding: spacing.sm, borderRadius: radius.button, backgroundColor: colors.bg },
  tileDanger: { backgroundColor: colors.dangerLight },
  hint: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingHorizontal: spacing.md, paddingVertical: 10, borderRadius: 10, backgroundColor: colors.amberLight },
});
