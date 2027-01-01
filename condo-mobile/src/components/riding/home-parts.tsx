/** Pieces of Home (Figma P03): what floats over the map and the two saved places. */
import type { ReactNode } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';

import { AppText, Icon, type IconName } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { colors, radius, shadow, spacing } from '@/theme/tokens';

export function MapButton({ icon, label, tone, dot, onPress }: { icon: IconName; label: string; tone?: string; /** Something new behind it. */ dot?: boolean; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={label} hitSlop={4} onPress={onPress} style={({ pressed }) => [styles.button, pressed && styles.pressed]}>
      <Icon name={icon} size={22} color={tone ?? colors.dark} />
      {dot ? <View style={styles.dot} /> : null}
    </Pressable>
  );
}

export function PeakPill({ label }: { label: string }) {
  return (
    <View style={styles.peak} accessible accessibilityLabel={label}>
      <View style={styles.bolt}>
        <Icon name="bolt" size={12} color={colors.white} />
      </View>
      <AppText variant="captionStrong" numberOfLines={1} adjustsFontSizeToFit minimumFontScale={0.7} style={styles.shrink}>
        {label}
      </AppText>
    </View>
  );
}

/** Home or Work. Without a place it asks for one; a long press changes it. */
export function PlaceBox({ icon, label, place, onPress, onChange }: { icon: IconName; label: string; place?: string; onPress: () => void; onChange: () => void }) {
  const { m } = useI18n();
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${label}. ${place ?? m.home.addPlace}`}
      accessibilityActions={place ? [{ name: 'change', label: m.home.changePlace }] : undefined}
      onAccessibilityAction={onChange}
      onPress={onPress}
      onLongPress={onChange}
      style={({ pressed }) => [styles.place, pressed && styles.pressed]}>
      <View style={styles.placeIcon}>
        <Icon name={icon} size={16} color={colors.teal} />
      </View>
      <View style={styles.flex}>
        <AppText variant="captionStrong">{label}</AppText>
        <AppText variant="micro" color={place ? colors.gray : colors.teal} numberOfLines={1} style={styles.regular}>
          {place ?? m.home.addPlace}
        </AppText>
      </View>
    </Pressable>
  );
}

export function SectionHead({ title, action, onPress }: { title: string; action?: string; onPress?: () => void }) {
  return (
    <View style={styles.head}>
      <AppText variant="section" accessibilityRole="header" style={styles.flex}>
        {title}
      </AppText>
      {action ? (
        <Pressable accessibilityRole="button" hitSlop={14} onPress={onPress}>
          <AppText variant="labelStrong" color={colors.teal}>
            {action}
          </AppText>
        </Pressable>
      ) : null}
    </View>
  );
}

/** The space of a ride card while there is none to show. */
export function RideCardSpace({ children }: { children: ReactNode }) {
  return <View style={styles.space}>{children}</View>;
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shrink: { flexShrink: 1 },
  regular: { fontWeight: '400' },
  pressed: { opacity: 0.8 },
  button: { width: 44, height: 44, borderRadius: 22, backgroundColor: colors.white, alignItems: 'center', justifyContent: 'center', ...shadow.float },
  dot: { position: 'absolute', top: 11, right: 12, width: 9, height: 9, borderRadius: 5, borderWidth: 1.5, borderColor: colors.white, backgroundColor: colors.danger },
  peak: { flexShrink: 1, height: 42, borderRadius: 21, paddingLeft: 12, paddingRight: 16, flexDirection: 'row', alignItems: 'center', gap: 6, backgroundColor: colors.white, ...shadow.float },
  bolt: { width: 22, height: 22, borderRadius: 11, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.amber },
  place: { flex: 1, minHeight: 54, flexDirection: 'row', alignItems: 'center', gap: 10, paddingHorizontal: 12, borderRadius: radius.md, borderWidth: 1, borderColor: colors.line, backgroundColor: colors.white },
  placeIcon: { width: 32, height: 32, borderRadius: 16, backgroundColor: colors.tealBg, alignItems: 'center', justifyContent: 'center' },
  head: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  space: { minHeight: 202, justifyContent: 'center', borderRadius: radius.lg, borderWidth: 1, borderColor: colors.line, backgroundColor: colors.white },
});
