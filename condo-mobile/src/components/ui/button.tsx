import { ActivityIndicator, Pressable, StyleSheet, View } from 'react-native';

import { colors, radius, spacing, touchTarget } from '@/theme/tokens';

import { Icon, type IconName } from './icon';
import { AppText } from './text';

type Variant = 'primary' | 'secondary' | 'white' | 'gray' | 'dark' | 'outlineOnTeal' | 'soft' | 'ghost' | 'ghostOnTeal' | 'danger' | 'dangerOutline' | 'dangerGhost';

export interface ButtonProps {
  label: string;
  onPress?: () => void;
  variant?: Variant;
  /** In a row or card. */
  small?: boolean;
  icon?: IconName;
  disabled?: boolean;
  loading?: boolean;
  accessibilityHint?: string;
}

const STYLES: Record<Variant, { bg: string; fg: string; border?: string }> = {
  primary: { bg: colors.amber, fg: colors.onAmber },
  secondary: { bg: colors.teal, fg: colors.onTeal },
  white: { bg: colors.white, fg: colors.dark, border: colors.line },
  gray: { bg: colors.bg, fg: colors.dark },
  dark: { bg: colors.dark, fg: colors.white },
  outlineOnTeal: { bg: 'transparent', fg: colors.onTeal, border: colors.onTealMuted },
  soft: { bg: colors.tealBg, fg: colors.teal },
  ghost: { bg: 'transparent', fg: colors.teal },
  danger: { bg: colors.danger, fg: colors.white },
  dangerOutline: { bg: colors.white, fg: colors.danger, border: colors.danger },
  dangerGhost: { bg: 'transparent', fg: colors.danger },
  ghostOnTeal: { bg: 'transparent', fg: colors.onTealMuted },
};

export function Button({ label, onPress, variant = 'primary', small, icon, disabled, loading, accessibilityHint }: ButtonProps) {
  const s = STYLES[variant];
  const inactive = disabled || loading;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityHint={accessibilityHint}
      accessibilityState={{ disabled: !!inactive, busy: !!loading }}
      disabled={inactive}
      hitSlop={small ? 6 : undefined}
      onPress={onPress}
      style={({ pressed }) => [
        styles.base,
        small && styles.small,
        { backgroundColor: s.bg, borderColor: s.border ?? 'transparent', borderWidth: s.border ? 1 : 0 },
        pressed && styles.pressed,
        inactive && styles.disabled,
      ]}>
      {loading ? (
        <ActivityIndicator color={s.fg} />
      ) : (
        <View style={styles.row}>
          {icon ? <Icon name={icon} size={small ? 16 : 20} color={s.fg} /> : null}
          <AppText variant={small ? 'captionStrong' : 'name'} align="center" color={s.fg}>
            {label}
          </AppText>
        </View>
      )}
    </Pressable>
  );
}

const styles = StyleSheet.create({
  base: {
    minHeight: touchTarget + 8,
    borderRadius: radius.button,
    paddingHorizontal: spacing.lg,
    alignItems: 'center',
    justifyContent: 'center',
  },
  small: { minHeight: 36, paddingHorizontal: 14 },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  pressed: { opacity: 0.85 },
  disabled: { opacity: 0.5 },
});
