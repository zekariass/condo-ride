import { ActivityIndicator, Pressable, StyleSheet, View } from 'react-native';

import { colors, radius, spacing, touchTarget } from '@/theme/tokens';

import { Icon, type IconName } from './icon';
import { AppText } from './text';

type Variant = 'primary' | 'secondary' | 'outlineOnTeal' | 'soft' | 'ghost' | 'ghostOnTeal' | 'danger' | 'dangerOutline';

export interface ButtonProps {
  label: string;
  onPress?: () => void;
  variant?: Variant;
  icon?: IconName;
  disabled?: boolean;
  loading?: boolean;
  accessibilityHint?: string;
}

const STYLES: Record<Variant, { bg: string; fg: string; border?: string }> = {
  primary: { bg: colors.amber, fg: colors.onAmber },
  secondary: { bg: colors.teal, fg: colors.onTeal },
  outlineOnTeal: { bg: 'transparent', fg: colors.onTeal, border: colors.onTealMuted },
  soft: { bg: colors.tealBg, fg: colors.teal },
  ghost: { bg: 'transparent', fg: colors.teal },
  danger: { bg: colors.danger, fg: colors.white },
  dangerOutline: { bg: colors.white, fg: colors.danger, border: colors.danger },
  ghostOnTeal: { bg: 'transparent', fg: colors.onTealMuted },
};

export function Button({ label, onPress, variant = 'primary', icon, disabled, loading, accessibilityHint }: ButtonProps) {
  const s = STYLES[variant];
  const inactive = disabled || loading;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityHint={accessibilityHint}
      accessibilityState={{ disabled: !!inactive, busy: !!loading }}
      disabled={inactive}
      onPress={onPress}
      style={({ pressed }) => [
        styles.base,
        { backgroundColor: s.bg, borderColor: s.border ?? 'transparent', borderWidth: s.border ? 1.5 : 0 },
        pressed && styles.pressed,
        inactive && styles.disabled,
      ]}>
      {loading ? (
        <ActivityIndicator color={s.fg} />
      ) : (
        <View style={styles.row}>
          {icon ? <Icon name={icon} size={20} color={s.fg} /> : null}
          <AppText variant="bodyStrong" align="center" color={s.fg}>
            {label}
          </AppText>
        </View>
      )}
    </Pressable>
  );
}

const styles = StyleSheet.create({
  base: {
    minHeight: touchTarget + 4,
    borderRadius: radius.md,
    paddingHorizontal: spacing.lg,
    alignItems: 'center',
    justifyContent: 'center',
  },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  pressed: { opacity: 0.85 },
  disabled: { opacity: 0.5 },
});
