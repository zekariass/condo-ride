import { useEffect } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeAreaView } from 'react-native-safe-area-context';

import { AppText, Button, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { driveIntent } from '@/session/drive-intent';
import { colors, radius, spacing } from '@/theme/tokens';

/**
 * P01 Welcome (Figma node 21:2): brand, language switch, value proposition, get started / drive.
 * Both actions start phone sign-in; "I want to drive" then opens the driver application.
 */
export default function Welcome() {
  const { m, language, setLanguage } = useI18n();
  const router = useRouter();
  const { lang } = useLocalSearchParams<{ lang?: string }>();

  const start = (drive: boolean) => {
    driveIntent.set(drive);
    router.push('/phone');
  };

  // Development builds only: `…/--/welcome?lang=am|en` sets the language (simulator checks without tapping).
  // Signing in: `…/--/phone?phone=…`.
  useEffect(() => {
    if (!__DEV__) return;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
  }, [lang, setLanguage]);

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
        <Button label={m.welcome.getStarted} onPress={() => start(false)} />
        <Button label={m.welcome.drive} variant="outlineOnTeal" icon="car" onPress={() => start(true)} />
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
});
