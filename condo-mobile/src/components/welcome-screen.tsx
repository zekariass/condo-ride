/** The teal screen with the brand and the switch of language: P01 Welcome and P01c Update the app. */
import { type ReactNode, useState } from 'react';
import { Pressable, StyleSheet, useWindowDimensions, View } from 'react-native';
import { Image } from 'expo-image';
import { SafeAreaView } from 'react-native-safe-area-context';

import { AppText, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { colors, radius, spacing } from '@/theme/tokens';

/** Height by width of the drawing (Figma 21:3 without its two circles; exported, as the app draws no vectors). */
const DRAWING = 236 / 390;

/** `children`: the buttons. */
export function WelcomeScreen({ title, body, children }: { title: string; body: string; children: ReactNode }) {
  const { m, language, setLanguage } = useI18n();
  const { width } = useWindowDimensions();
  const [room, setRoom] = useState(0);
  const height = width * DRAWING;
  return (
    <SafeAreaView style={styles.safe}>
      <View style={[styles.circle, styles.sun]} />
      <View style={styles.header}>
        <View style={styles.brand}>
          <Image source={require('@/assets/images/logo.png')} style={styles.logo} accessible={false} />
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

      <View
        style={styles.picture}
        onLayout={(event) => setRoom(event.nativeEvent.layout.height)}
        accessibilityElementsHidden
        importantForAccessibility="no-hide-descendants">
        {/* Rather no drawing than half of one: small phones, large text. */}
        {room >= height ? (
          <View style={{ height }}>
            <View style={[styles.circle, styles.ground]} />
            <Image source={require('@/assets/images/welcome.png')} style={StyleSheet.absoluteFill} contentFit="fill" />
          </View>
        ) : null}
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
  safe: { flex: 1, backgroundColor: colors.teal, overflow: 'hidden' },
  header: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingTop: spacing.md, paddingHorizontal: spacing.xxl },
  brand: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  logo: { width: 40, height: 40 },
  language: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.xs,
    paddingHorizontal: spacing.md,
    minHeight: 36,
    borderRadius: radius.pill,
    backgroundColor: 'rgba(255,255,255,0.16)',
  },
  circle: { position: 'absolute', backgroundColor: 'rgba(255,255,255,0.05)', borderRadius: 120 },
  sun: { top: -30, right: -60, width: 240, height: 240 },
  ground: { top: '61%', left: -50, width: 180, height: 180 },
  picture: { flex: 1, justifyContent: 'center' },
  copy: { gap: spacing.md, paddingHorizontal: spacing.xxl, paddingBottom: spacing.xxl },
  actions: { gap: spacing.md, paddingHorizontal: spacing.xxl, paddingBottom: spacing.lg },
});
