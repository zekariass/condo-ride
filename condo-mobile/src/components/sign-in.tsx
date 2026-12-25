/** Building blocks of P02 Sign in (Figma P02a 40:2 phone, P02 21:88 code). */
import type { ReactNode } from 'react';
import { Pressable, ScrollView, StyleSheet, TextInput, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeAreaView } from 'react-native-safe-area-context';

import { AppText, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { colors, ethiopianFlag, fontFamily, spacing, typography } from '@/theme/tokens';

export function SignInScreen({ title, subtitle, children }: { title: string; subtitle: string; children: ReactNode }) {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <SafeAreaView style={styles.safe}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={m.signIn.back}
        hitSlop={8}
        onPress={() => (router.canGoBack() ? router.back() : router.replace('/welcome'))}
        style={styles.back}>
        <Icon name="back" size={24} />
      </Pressable>
      <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <AppText variant="display" accessibilityRole="header">
          {title}
        </AppText>
        <AppText variant="body" color={colors.gray}>
          {subtitle}
        </AppText>
        <View style={styles.body}>{children}</View>
      </ScrollView>
    </SafeAreaView>
  );
}

/** Ethiopian flag (green, yellow, red with the blue emblem disc), drawn so it needs no image asset. */
function Flag() {
  return (
    <View style={styles.flag} accessibilityElementsHidden importantForAccessibility="no">
      <View style={[styles.stripe, { backgroundColor: ethiopianFlag.green }]} />
      <View style={[styles.stripe, { backgroundColor: ethiopianFlag.yellow }]} />
      <View style={[styles.stripe, { backgroundColor: ethiopianFlag.red }]} />
      <View style={styles.emblem} />
    </View>
  );
}

interface PhoneFieldProps {
  /** National digits as typed (after +251). */
  value: string;
  onChangeText?: (text: string) => void;
  onSubmitEditing?: () => void;
  /** Read-only display with an Edit action (verify step). */
  onEdit?: () => void;
  invalid?: boolean;
  focused?: boolean;
  onFocus?: () => void;
  onBlur?: () => void;
  autoFocus?: boolean;
}

export function PhoneField({ value, onChangeText, onSubmitEditing, onEdit, invalid, focused, onFocus, onBlur, autoFocus }: PhoneFieldProps) {
  const { m } = useI18n();
  const editable = !onEdit;
  return (
    <View
      style={[
        styles.field,
        editable && styles.fieldEditable,
        focused && styles.fieldFocused,
        invalid && styles.fieldInvalid,
      ]}>
      <Flag />
      <AppText variant="bodyStrong" style={styles.latin}>
        +251
      </AppText>
      {editable ? (
        <TextInput
          autoFocus={autoFocus}
          value={value}
          onChangeText={onChangeText}
          onSubmitEditing={onSubmitEditing}
          onFocus={onFocus}
          onBlur={onBlur}
          placeholder="91 234 5678"
          placeholderTextColor={colors.gray}
          keyboardType="phone-pad"
          textContentType="telephoneNumber"
          autoComplete="tel"
          returnKeyType="done"
          accessibilityLabel={m.signIn.phoneLabel}
          style={styles.input}
        />
      ) : (
        <>
          <AppText variant="bodyStrong" style={[styles.latin, styles.grow]}>
            {value}
          </AppText>
          <Pressable accessibilityRole="button" onPress={onEdit} hitSlop={8}>
            <AppText variant="captionStrong" color={colors.teal}>
              {m.signIn.edit}
            </AppText>
          </Pressable>
        </>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.white },
  back: { width: 44, height: 44, marginLeft: spacing.md, marginTop: spacing.sm, alignItems: 'center', justifyContent: 'center' },
  content: { paddingHorizontal: spacing.xxl, paddingTop: spacing.md, paddingBottom: spacing.xxxl, gap: spacing.lg },
  body: { gap: spacing.lg, paddingTop: spacing.xs },
  field: {
    minHeight: 56,
    borderRadius: 14,
    backgroundColor: colors.bg,
    paddingHorizontal: 14,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    borderWidth: 2,
    borderColor: 'transparent',
  },
  fieldEditable: { backgroundColor: colors.white, borderColor: colors.line },
  fieldFocused: { borderColor: colors.teal },
  fieldInvalid: { borderColor: colors.danger },
  flag: { width: 28, height: 20, borderRadius: 3, overflow: 'hidden', alignItems: 'center', justifyContent: 'center' },
  stripe: { flex: 1, alignSelf: 'stretch' },
  emblem: { position: 'absolute', width: 9, height: 9, borderRadius: 5, backgroundColor: ethiopianFlag.blue },
  // Digits always use Inter, also in the Amharic UI.
  latin: { fontFamily: fontFamily.latin },
  grow: { flex: 1 },
  input: {
    flex: 1,
    ...typography.bodyStrong,
    lineHeight: undefined,
    fontFamily: fontFamily.latin,
    color: colors.dark,
    paddingVertical: spacing.md,
  },
});
