/** The frame of every application step (Figma D08–D12): header with step count, progress, content, one main action. */
import { useEffect, useRef, type ComponentRef, type ReactNode } from 'react';
import { KeyboardAvoidingView, Platform, Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';

import { AppText, Button, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

interface Props {
  title: string;
  subtitle?: string;
  /** 0–1. */
  progress?: number;
  action?: { label: string; onPress: () => void; disabled?: boolean; loading?: boolean };
  /** Instead of `action`, when one button is not enough. */
  footer?: ReactNode;
  /** Shown above the action. */
  error?: string | null;
  refreshControl?: React.ComponentProps<typeof ScrollView>['refreshControl'];
  /** A new value scrolls to the top, for a notice that has just appeared there. */
  topOn?: unknown;
  /** Starts at the end, and a new value scrolls there again: a conversation. */
  endOn?: unknown;
  children: ReactNode;
}

export function StepScreen({ title, subtitle, progress, action, footer, error, refreshControl, topOn, endOn, children }: Props) {
  const { m } = useI18n();
  const goBack = useLeave();
  const { bottom } = useSafeAreaInsets();
  const dev = useDevParams();
  const scroll = useRef<ComponentRef<typeof ScrollView>>(null);
  useEffect(() => {
    if (topOn) scroll.current?.scrollTo({ y: 0, animated: true });
  }, [topOn]);
  const ended = useRef<unknown>(undefined);
  const toEnd = __DEV__ && dev.scroll === 'end';
  useEffect(() => {
    if (!toEnd) return;
    const timer = setTimeout(() => scroll.current?.scrollToEnd({ animated: false }), 2500);
    return () => clearTimeout(timer);
  }, [toEnd]);
  const hasFooter = !!action || !!footer || !!error;
  return (
    <SafeAreaView edges={['top']} style={styles.safe}>
      <KeyboardAvoidingView style={styles.flex} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <View style={styles.header}>
          <Pressable accessibilityRole="button" accessibilityLabel={m.drive.back} hitSlop={8} onPress={goBack} style={styles.back}>
            <Icon name="back" size={24} />
          </Pressable>
          <View style={styles.flex}>
            <AppText variant="heading" accessibilityRole="header">
              {title}
            </AppText>
            {subtitle ? (
              <AppText variant="caption" color={colors.gray}>
                {subtitle}
              </AppText>
            ) : null}
          </View>
        </View>
        {progress !== undefined ? (
          <View style={styles.progressTrack} accessibilityElementsHidden importantForAccessibility="no-hide-descendants">
            <View style={[styles.progressFill, { width: `${Math.round(progress * 100)}%` }]} />
          </View>
        ) : null}
        <ScrollView
          ref={scroll}
          style={styles.flex}
          contentContainerStyle={[styles.content, !hasFooter && { paddingBottom: spacing.xl + bottom }]}
          keyboardShouldPersistTaps="handled"
          onContentSizeChange={() => {
            if (endOn === undefined || endOn === ended.current) return;
            scroll.current?.scrollToEnd({ animated: ended.current !== undefined });
            ended.current = endOn;
          }}
          refreshControl={refreshControl}>
          {children}
        </ScrollView>
        {hasFooter ? (
          <View style={[styles.footer, { paddingBottom: spacing.md + bottom }]}>
            {error ? (
              <AppText variant="caption" color={colors.danger} accessibilityLiveRegion="polite" accessibilityRole="alert">
                {error}
              </AppText>
            ) : null}
            {action ? <Button variant="secondary" {...action} /> : null}
            {footer}
          </View>
        ) : null}
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

/** Back, or to the first tab when the screen was opened directly. */
function useLeave(): () => void {
  const router = useRouter();
  const { session } = useSession();
  const driving = session.status === 'signedIn' && session.mode === 'driver';
  return () => (router.canGoBack() ? router.back() : router.replace(driving ? '/today' : '/'));
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.bg },
  flex: { flex: 1 },
  header: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm, paddingHorizontal: spacing.md, minHeight: 56 },
  back: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center' },
  progressTrack: { height: 6, borderRadius: 3, backgroundColor: colors.line, marginHorizontal: spacing.xl, overflow: 'hidden' },
  progressFill: { height: 6, borderRadius: 3, backgroundColor: colors.teal },
  content: { padding: spacing.xl, paddingTop: spacing.lg, gap: spacing.lg },
  footer: {
    backgroundColor: colors.white,
    paddingHorizontal: spacing.xl,
    paddingTop: spacing.md,
    gap: spacing.sm,
    borderTopWidth: StyleSheet.hairlineWidth,
    borderColor: colors.line,
  },
});
