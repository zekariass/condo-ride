import type { ComponentProps, ReactNode } from 'react';
import { ScrollView, StyleSheet, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { colors, spacing } from '@/theme/tokens';

import { AppText } from './text';

/** Standard tab screen: title, scrollable content on the light-gray app background. */
export function Screen({ title, refreshControl, children }: {
  title: string;
  refreshControl?: ComponentProps<typeof ScrollView>['refreshControl'];
  children: ReactNode;
}) {
  return (
    <SafeAreaView style={styles.safe} edges={['top']}>
      <ScrollView contentContainerStyle={styles.content} refreshControl={refreshControl}>
        <AppText variant="title" accessibilityRole="header">
          {title}
        </AppText>
        <View style={styles.body}>{children}</View>
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.bg },
  content: { padding: spacing.xl, gap: spacing.lg },
  body: { gap: spacing.lg },
});
