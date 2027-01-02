/** Small parts shared by the driver application screens (Figma D01, D08–D12). */
import type { ComponentProps, ReactNode } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, TextInput, View } from 'react-native';

import { AppText, Icon, type IconName } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { colors, fontFamily, radius, spacing, touchTarget, typography } from '@/theme/tokens';

const NOTICE = {
  info: { bg: colors.tealBg, fg: colors.tealDark, icon: 'info' },
  warning: { bg: colors.amberLight, fg: colors.amberInk, icon: 'info' },
  danger: { bg: colors.dangerLight, fg: colors.danger, icon: 'alert' },
  success: { bg: colors.successLight, fg: colors.success, icon: 'tick' },
} as const;

export function Notice({ tone = 'info', icon, title, body }: { tone?: keyof typeof NOTICE; /** Null: without one. */ icon?: IconName | null; title?: string; body: string }) {
  const t = NOTICE[tone];
  return (
    <View style={[styles.notice, { backgroundColor: t.bg }]} accessible accessibilityRole={tone === 'danger' ? 'alert' : undefined}>
      {icon === null ? null : <Icon name={icon ?? t.icon} size={18} color={t.fg} />}
      <View style={styles.noticeText}>
        {title ? (
          <AppText variant="captionStrong" color={t.fg}>
            {title}
          </AppText>
        ) : null}
        <AppText variant="caption" color={t.fg}>
          {body}
        </AppText>
      </View>
    </View>
  );
}

export function Labelled({ label, error, help, children }: { label: string; error?: string; help?: string; children: ReactNode }) {
  return (
    <View style={styles.field}>
      <AppText variant="captionStrong">{label}</AppText>
      {children}
      {error || help ? (
        <AppText variant="caption" color={error ? colors.danger : colors.gray} accessibilityLiveRegion={error ? 'polite' : 'none'}>
          {error ?? help}
        </AppText>
      ) : null}
    </View>
  );
}

interface TextFieldProps extends ComponentProps<typeof TextInput> {
  label: string;
  error?: string;
  help?: string;
}

export function TextField({ label, error, help, style, ...input }: TextFieldProps) {
  const { language } = useI18n();
  return (
    <Labelled label={label} error={error} help={help}>
      <TextInput
        {...input}
        accessibilityLabel={label}
        accessibilityHint={error ?? help}
        placeholderTextColor={colors.gray}
        style={[
          styles.input,
          { fontFamily: language === 'am' ? fontFamily.ethiopic : fontFamily.latin },
          error ? styles.inputError : null,
          style,
        ]}
      />
    </Labelled>
  );
}

/** Looks like a field, opens a picker. */
export function PickerField({ label, value, placeholder, icon, error, disabled, onPress }: {
  label: string;
  value?: string;
  placeholder: string;
  icon: IconName;
  error?: string;
  disabled?: boolean;
  onPress: () => void;
}) {
  return (
    <Labelled label={label} error={error}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={label}
        accessibilityValue={{ text: value ?? placeholder }}
        accessibilityState={{ disabled: !!disabled }}
        disabled={disabled}
        onPress={onPress}
        style={[styles.input, styles.picker, error ? styles.inputError : null]}>
        <AppText variant="body" color={value ? colors.dark : colors.gray} style={styles.flex}>
          {value ?? placeholder}
        </AppText>
        <Icon name={icon} size={18} color={colors.gray} />
      </Pressable>
    </Labelled>
  );
}

export function Tips({ items }: { items: string[] }) {
  return (
    <View style={styles.tips}>
      {items.map((item) => (
        <View key={item} style={styles.tip}>
          <Icon name="tick" size={16} color={colors.success} />
          <AppText variant="caption" style={styles.flex}>
            {item}
          </AppText>
        </View>
      ))}
    </View>
  );
}

export function Loading() {
  return (
    <View style={styles.loading}>
      <ActivityIndicator color={colors.teal} size="large" />
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  notice: { flexDirection: 'row', gap: spacing.md, padding: spacing.md, borderRadius: radius.md },
  noticeText: { flex: 1, gap: spacing.xxs },
  field: { gap: spacing.xs + spacing.xxs },
  input: {
    minHeight: touchTarget,
    borderWidth: 1.5,
    borderColor: colors.line,
    borderRadius: radius.md,
    backgroundColor: colors.white,
    paddingHorizontal: spacing.md,
    paddingVertical: spacing.md,
    fontSize: typography.body.fontSize,
    color: colors.dark,
  },
  inputError: { borderColor: colors.danger },
  picker: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  tips: { gap: spacing.sm },
  tip: { flexDirection: 'row', gap: spacing.sm, alignItems: 'flex-start' },
  loading: { paddingVertical: spacing.xxxl * 2, alignItems: 'center' },
});
