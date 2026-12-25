import { useEffect } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeAreaView } from 'react-native-safe-area-context';

import { AppText, Button, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { colors, radius, spacing } from '@/theme/tokens';

/**
 * P01 Welcome (Figma node 21:2): brand, language switch, value proposition, get started / drive.
 * Both actions start phone sign-in; driver onboarding follows sign-in (M2).
 */
export default function Welcome() {
  const { m, language, setLanguage } = useI18n();
  const router = useRouter();
  const { devPreviewDriver } = useSession();
  const { dev, lang } = useLocalSearchParams<{ dev?: string; lang?: string }>();

  // Development builds only: `…/--/welcome?lang=am|en` sets the language and `dev=driver` opens the driver
  // preview (simulator checks without tapping). Passenger checks use real sign-in: `…/--/phone?phone=…`.
  useEffect(() => {
    if (!__DEV__) return;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (dev === 'driver') devPreviewDriver();
  }, [dev, lang, devPreviewDriver, setLanguage]);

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
          {m.welcome.title}
        </AppText>
        <AppText variant="body" color={colors.onTealMuted}>
          {m.welcome.subtitle}
        </AppText>
      </View>

      <View style={styles.actions}>
        <Button label={m.welcome.getStarted} onPress={() => router.push('/phone')} />
        <Button label={m.welcome.drive} variant="outlineOnTeal" icon="car" onPress={() => router.push('/phone')} />
        {__DEV__ ? (
          <View style={styles.dev}>
            <Button label={m.welcome.devPreviewDriver} variant="ghostOnTeal" onPress={devPreviewDriver} />
          </View>
        ) : null}
      </View>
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
  dev: { borderTopWidth: StyleSheet.hairlineWidth, borderColor: colors.onTealMuted, paddingTop: spacing.sm },
});
