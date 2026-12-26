import type { ComponentProps, ReactNode } from 'react';
import { ScrollView, StyleSheet, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { colors, spacing } from '@/theme/tokens';

import { AppText } from './text';

/** Standard tab screen: title, scrollable content on the light-gray app background. */
export function Screen({ title, action, refreshControl, children }: {
  title: string;
  /** Beside the title. */
  action?: ReactNode;
  refreshControl?: ComponentProps<typeof ScrollView>['refreshControl'];
  children: ReactNode;
}) {
  return (
    <SafeAreaView style={styles.safe} edges={['top']}>
      <ScrollView contentContainerStyle={styles.content} refreshControl={refreshControl}>
        <View style={styles.head}>
          <AppText variant="title" accessibilityRole="header" style={styles.title}>
            {title}
          </AppText>
          {action}
        </View>
        <View style={styles.body}>{children}</View>
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.bg },
  content: { padding: spacing.xl, gap: spacing.lg },
  head: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  title: { flex: 1 },
  body: { gap: spacing.lg },
});
