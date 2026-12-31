/** Terms of use and privacy policy. The texts are pages of the website (W05), so everybody reads the same version. */
import { openBrowserAsync } from 'expo-web-browser';
import { Pressable, StyleSheet, View } from 'react-native';

import { useAppConfig } from '@/api/queries';
import { AppText, ListRow } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { colors, spacing } from '@/theme/tokens';

/** Opens a page over the app; empty until the server has said where the website is. */
export function useLegalPages(): { page: 'terms' | 'privacy'; label: string; open: () => void }[] {
  const { m, language } = useI18n();
  const website = useAppConfig().data?.websiteUrl;
  if (!website) return [];
  return (['terms', 'privacy'] as const).map((page) => ({
    page,
    label: m.account[page],
    open: () => void openBrowserAsync(`${website}/${language}/${page}`).catch(() => undefined),
  }));
}

/** Under the sign-in buttons. */
export function AgreeToTerms() {
  const { m } = useI18n();
  const pages = useLegalPages();
  return (
    <View>
      <AppText variant="micro" color={colors.gray}>
        {m.signIn.terms}
      </AppText>
      <View style={styles.links}>
        {pages.map(({ label, open }) => (
          <Pressable key={label} accessibilityRole="link" onPress={open} style={styles.link}>
            <AppText variant="captionStrong" color={colors.teal}>
              {label}
            </AppText>
          </Pressable>
        ))}
      </View>
    </View>
  );
}

/** In the account of passengers and drivers. */
export function LegalRows() {
  return useLegalPages().map(({ label, open }) => <ListRow key={label} icon="file" label={label} onPress={open} />);
}

/** Beside what a person can do with their data. */
export function PrivacyRow() {
  return useLegalPages()
    .filter(({ page }) => page === 'privacy')
    .map(({ label, open }) => <ListRow key={label} icon="shield" label={label} onPress={open} />);
}

const styles = StyleSheet.create({
  links: { flexDirection: 'row', flexWrap: 'wrap', columnGap: spacing.xl },
  link: { minHeight: 44, justifyContent: 'center' },
});
