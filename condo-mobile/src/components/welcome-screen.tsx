/** The teal screen with the brand and the switch of language: P01 Welcome and P01c Update the app. */
import type { ReactNode } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { AppText, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { colors, radius, spacing } from '@/theme/tokens';

/** `children`: the buttons. */
export function WelcomeScreen({ title, body, children }: { title: string; body: string; children: ReactNode }) {
  const { m, language, setLanguage } = useI18n();
  return (
    <SafeAreaView style={styles.safe}>
      <View style={styles.header}>
        <View style={styles.brand}>
          <View style={styles.logo}>
            <AppText variant="title" color={colors.white}>
              C
            </AppText>
          </View>
          <AppText variant="heading" color={colors.white}>
            {m.common.appName}
          </AppText>
        </View>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel={m.language.label}
          onPress={() => setLanguage(language === 'am' ? 'en' : 'am')}
          style={styles.language}>
          <Icon name="globe" size={16} color={colors.white} />
          <AppText variant="captionStrong" color={colors.white}>
            {language === 'am' ? m.language.en : m.language.am}
          </AppText>
        </Pressable>
      </View>

      <View style={styles.illustration} accessibilityElementsHidden importantForAccessibility="no-hide-descendants">
        <View style={styles.road} />
        <View style={[styles.stop, { left: '14%' }]} />
        <View style={[styles.stop, styles.stopEnd, { right: '14%' }]} />
      </View>

      <View style={styles.copy}>
        <AppText variant="display" color={colors.white}>
          {title}
        </AppText>
        <AppText variant="body" color={colors.onTealMuted}>
          {body}
        </AppText>
      </View>

      <View style={styles.actions}>{children}</View>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.teal, paddingHorizontal: spacing.xxl },
  header: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingTop: spacing.md },
  brand: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  logo: {
    width: 40,
    height: 40,
    borderRadius: radius.md,
    backgroundColor: colors.amber,
    alignItems: 'center',
    justifyContent: 'center',
  },
  language: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.xs,
    paddingHorizontal: spacing.md,
    minHeight: 36,
    borderRadius: radius.pill,
    backgroundColor: 'rgba(255,255,255,0.16)',
  },
  illustration: { flex: 1, justifyContent: 'center' },
  road: { height: 22, borderRadius: 11, backgroundColor: colors.tealDark, transform: [{ rotate: '-6deg' }] },
  stop: {
    position: 'absolute',
    width: 18,
    height: 18,
    borderRadius: 9,
    borderWidth: 4,
    borderColor: colors.white,
    backgroundColor: colors.teal,
  },
  stopEnd: { borderRadius: 4, backgroundColor: colors.amber, borderColor: colors.white },
  copy: { gap: spacing.md, paddingBottom: spacing.xxl },
  actions: { gap: spacing.md, paddingBottom: spacing.lg },
});
