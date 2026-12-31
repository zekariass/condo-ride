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
  /** In the middle, without anything under or beside it. Without one the content says what this is. */
  title?: string;
  subtitle?: string;
  /** Opposite the back button. */
  aside?: ReactNode;
  /** A cross instead of the arrow: this is the end of something. */
  closes?: boolean;
  onLeave?: () => void;
  white?: boolean;
  /** 0–1. */
  progress?: number;
  action?: { label: string; onPress: () => void; disabled?: boolean; loading?: boolean };
  /** Instead of `action`, when one button is not enough. */
  footer?: ReactNode;
  /** Over the footer, on the gray of the content. */
  aboveFooter?: ReactNode;
  /** Shown above the action. */
  error?: string | null;
  refreshControl?: React.ComponentProps<typeof ScrollView>['refreshControl'];
  /** A new value scrolls to the top, for a notice that has just appeared there. */
  topOn?: unknown;
  /** Starts at the end, and a new value scrolls there again: a conversation. */
  endOn?: unknown;
  children: ReactNode;
}

export function StepScreen({ title, subtitle, aside, closes, onLeave, white, progress, action, footer, aboveFooter, error, refreshControl, topOn, endOn, children }: Props) {
  const { m } = useI18n();
  const back = useLeave();
  const goBack = onLeave ?? back;
  const middle = !subtitle && !aside && progress === undefined;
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
    <SafeAreaView edges={['top']} style={[styles.safe, white && styles.white]}>
      <KeyboardAvoidingView style={styles.flex} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <View style={styles.header}>
          <Pressable accessibilityRole="button" accessibilityLabel={closes ? m.drive.close : m.drive.back} hitSlop={8} onPress={goBack} style={styles.back}>
            <Icon name={closes ? 'close' : 'back'} size={closes ? 20 : 24} />
          </Pressable>
          <View style={styles.flex}>
            {title ? (
              <AppText variant="heading" accessibilityRole="header" align={middle ? 'center' : 'left'}>
                {title}
              </AppText>
            ) : null}
            {subtitle ? (
              <AppText variant="caption" color={colors.gray}>
                {subtitle}
              </AppText>
            ) : null}
          </View>
          {aside ? <View style={styles.aside}>{aside}</View> : middle ? <View style={styles.back} /> : null}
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
        {aboveFooter}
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
export function useLeave(): () => void {
  const router = useRouter();
  const { session } = useSession();
  const driving = session.status === 'signedIn' && session.mode === 'driver';
  return () => (router.canGoBack() ? router.back() : router.replace(driving ? '/today' : '/'));
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.bg },
  white: { backgroundColor: colors.white },
  flex: { flex: 1 },
  // As far from the edge as the content; the back button's own space makes up for it on the other side.
  aside: { marginRight: spacing.xl - spacing.md },
  header: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm, paddingHorizontal: spacing.md, minHeight: 56 },
  back: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center' },
  progressTrack: { height: 6, borderRadius: 3, backgroundColor: colors.line, marginHorizontal: spacing.xl, overflow: 'hidden' },
  progressFill: { height: 6, borderRadius: 3, backgroundColor: colors.teal },
  content: { padding: spacing.xl, paddingTop: spacing.md, gap: spacing.md },
  footer: {
    backgroundColor: colors.white,
    paddingHorizontal: spacing.xl,
    paddingTop: 14,
    gap: spacing.sm,
  },
});
